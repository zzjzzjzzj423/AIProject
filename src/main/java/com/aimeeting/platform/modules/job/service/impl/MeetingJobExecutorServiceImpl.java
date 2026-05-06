package com.aimeeting.platform.modules.job.service.impl;

import com.aimeeting.platform.ai.domain.AsrRequest;
import com.aimeeting.platform.ai.domain.AsrResult;
import com.aimeeting.platform.ai.domain.LlmRequest;
import com.aimeeting.platform.ai.domain.LlmResult;
import com.aimeeting.platform.ai.guard.AiInvocationContext;
import com.aimeeting.platform.ai.guard.AiInvocationContextHolder;
import com.aimeeting.platform.ai.service.AsrTranscribeService;
import com.aimeeting.platform.ai.service.LlmAnalysisService;
import com.aimeeting.platform.ai.skill.PlannerSkill;
import com.aimeeting.platform.ai.skill.RepairSkill;
import com.aimeeting.platform.ai.skill.VerifySkill;
import com.aimeeting.platform.common.BizConstants;
import com.aimeeting.platform.common.exception.AiProviderException;
import com.aimeeting.platform.common.exception.BusinessException;
import com.aimeeting.platform.modules.analysis.entity.Analysis;
import com.aimeeting.platform.modules.analysis.entity.AnalysisEvidence;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisEvidenceMapper;
import com.aimeeting.platform.modules.analysis.mapper.AnalysisMapper;
import com.aimeeting.platform.modules.crm.service.CrmSyncService;
import com.aimeeting.platform.modules.file.entity.MeetingFile;
import com.aimeeting.platform.modules.file.mapper.MeetingFileMapper;
import com.aimeeting.platform.modules.job.entity.MeetingJob;
import com.aimeeting.platform.modules.job.mapper.MeetingJobMapper;
import com.aimeeting.platform.modules.job.service.JobExecutionOutcome;
import com.aimeeting.platform.modules.job.service.JobExecutionResult;
import com.aimeeting.platform.modules.job.service.MeetingJobExecutorService;
import com.aimeeting.platform.modules.meeting.entity.Meeting;
import com.aimeeting.platform.modules.meeting.mapper.MeetingMapper;
import com.aimeeting.platform.modules.transcript.entity.Transcript;
import com.aimeeting.platform.modules.transcript.entity.TranscriptSegment;
import com.aimeeting.platform.modules.transcript.mapper.TranscriptMapper;
import com.aimeeting.platform.modules.transcript.mapper.TranscriptSegmentMapper;
import com.aimeeting.platform.storage.service.MinioStorageService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class MeetingJobExecutorServiceImpl implements MeetingJobExecutorService {

    private static final int MAX_REPAIR_ATTEMPTS = 2;
    private static final String ANALYSIS_SCHEMA_VERSION = "v0.1";

    private final MeetingJobMapper meetingJobMapper;
    private final MeetingMapper meetingMapper;
    private final MeetingFileMapper meetingFileMapper;
    private final TranscriptMapper transcriptMapper;
    private final TranscriptSegmentMapper transcriptSegmentMapper;
    private final AnalysisMapper analysisMapper;
    private final AnalysisEvidenceMapper analysisEvidenceMapper;
    private final AsrTranscribeService asrTranscribeService;
    private final LlmAnalysisService llmAnalysisService;
    private final PlannerSkill plannerSkill;
    private final VerifySkill verifySkill;
    private final RepairSkill repairSkill;
    private final CrmSyncService crmSyncService;
    private final ObjectMapper objectMapper;
    private final MinioStorageService minioStorageService;

    public MeetingJobExecutorServiceImpl(
            MeetingJobMapper meetingJobMapper,
            MeetingMapper meetingMapper,
            MeetingFileMapper meetingFileMapper,
            TranscriptMapper transcriptMapper,
            TranscriptSegmentMapper transcriptSegmentMapper,
            AnalysisMapper analysisMapper,
            AnalysisEvidenceMapper analysisEvidenceMapper,
            AsrTranscribeService asrTranscribeService,
            LlmAnalysisService llmAnalysisService,
            PlannerSkill plannerSkill,
            VerifySkill verifySkill,
            RepairSkill repairSkill,
            CrmSyncService crmSyncService,
            ObjectMapper objectMapper,
            MinioStorageService minioStorageService
    ) {
        this.meetingJobMapper = meetingJobMapper;
        this.meetingMapper = meetingMapper;
        this.meetingFileMapper = meetingFileMapper;
        this.transcriptMapper = transcriptMapper;
        this.transcriptSegmentMapper = transcriptSegmentMapper;
        this.analysisMapper = analysisMapper;
        this.analysisEvidenceMapper = analysisEvidenceMapper;
        this.asrTranscribeService = asrTranscribeService;
        this.llmAnalysisService = llmAnalysisService;
        this.plannerSkill = plannerSkill;
        this.verifySkill = verifySkill;
        this.repairSkill = repairSkill;
        this.crmSyncService = crmSyncService;
        this.objectMapper = objectMapper;
        this.minioStorageService = minioStorageService;
    }

    @Override
    public JobExecutionResult executeJob(Long jobId) {
        MeetingJob job = meetingJobMapper.selectById(jobId);
        if (job == null) {
            return new JobExecutionResult(jobId, JobExecutionOutcome.SKIPPED_NOT_EXECUTABLE, 0, "Job not found");
        }

        if (BizConstants.JobStatus.RETRYING.equals(job.getStatus())) {
            updateJobStatus(job.getId(), BizConstants.JobStatus.PENDING, null, null, null, null);
            job = meetingJobMapper.selectById(job.getId());
        }

        if (job == null || !BizConstants.JobStatus.PENDING.equals(job.getStatus())) {
            return new JobExecutionResult(jobId, JobExecutionOutcome.SKIPPED_NOT_EXECUTABLE, 0, "Job not in PENDING state");
        }

        if (!canExecuteNow(job)) {
            return new JobExecutionResult(jobId, JobExecutionOutcome.SKIPPED_NOT_READY, job.getRetryCount(), "Dependency not ready");
        }

        updateJobStatus(job.getId(), BizConstants.JobStatus.RUNNING, null, null, null, true);
        MeetingJob runningJob = meetingJobMapper.selectById(job.getId());
        if (runningJob == null) {
            return new JobExecutionResult(jobId, JobExecutionOutcome.SKIPPED_NOT_EXECUTABLE, 0, "Job disappeared");
        }

        try {
            switch (runningJob.getJobType()) {
                case BizConstants.JobType.EXTRACT_AUDIO -> executeExtractAudio(runningJob.getMeetingId());
                case BizConstants.JobType.ASR_TRANSCRIBE -> executeAsrTranscribe(runningJob.getMeetingId());
                case BizConstants.JobType.LLM_ANALYSIS -> executeLlmAnalysis(runningJob.getMeetingId());
                case BizConstants.JobType.CRM_SYNC -> crmSyncService.executeSync(runningJob.getMeetingId());
                default -> throw new BusinessException("JOB_TYPE_UNSUPPORTED", "Unsupported job type: " + runningJob.getJobType());
            }
            updateJobStatus(runningJob.getId(), BizConstants.JobStatus.SUCCESS, null, null, null, true);
            MeetingJob successJob = meetingJobMapper.selectById(runningJob.getId());
            int retryCount = successJob == null || successJob.getRetryCount() == null ? 0 : successJob.getRetryCount();
            return new JobExecutionResult(runningJob.getId(), JobExecutionOutcome.SUCCESS, retryCount, null);
        } catch (Exception ex) {
            handleFailure(runningJob, ex);
            MeetingJob failed = meetingJobMapper.selectById(runningJob.getId());
            if (failed != null && BizConstants.JobStatus.PENDING.equals(failed.getStatus())) {
                int retryCount = failed.getRetryCount() == null ? 0 : failed.getRetryCount();
                return new JobExecutionResult(runningJob.getId(), JobExecutionOutcome.FAILED_RETRY_PENDING, retryCount, ex.getMessage());
            }
            int retryCount = failed == null || failed.getRetryCount() == null ? 0 : failed.getRetryCount();
            return new JobExecutionResult(runningJob.getId(), JobExecutionOutcome.FAILED_TERMINAL, retryCount, ex.getMessage());
        }
    }

    private boolean canExecuteNow(MeetingJob job) {
        Meeting meeting = meetingMapper.selectById(job.getMeetingId());
        if (meeting == null) {
            return false;
        }
        return switch (job.getJobType()) {
            case BizConstants.JobType.EXTRACT_AUDIO -> true;
            case BizConstants.JobType.ASR_TRANSCRIBE -> isAudioReady(meeting);
            case BizConstants.JobType.LLM_ANALYSIS -> hasSuccessfulTranscript(meeting.getId());
            case BizConstants.JobType.CRM_SYNC -> hasSuccessfulAnalysis(meeting.getId());
            default -> false;
        };
    }

    private void executeExtractAudio(Long meetingId) {
        Meeting meeting = requireMeeting(meetingId);
        ensureMeetingProcessing(meeting);

        if (!"VIDEO".equals(meeting.getSourceType())) {
            return;
        }
        MeetingFile video = meetingFileMapper.selectOne(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getMeetingId, meetingId)
                        .eq(MeetingFile::getFileType, BizConstants.FileType.ORIGINAL_VIDEO)
                        .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)
                        .last("LIMIT 1")
        );
        if (video == null) {
            throw new BusinessException("EXTRACT_AUDIO_SOURCE_MISSING", "No ORIGINAL_VIDEO found for meeting: " + meetingId);
        }

        MeetingFile extracted = meetingFileMapper.selectOne(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getMeetingId, meetingId)
                        .eq(MeetingFile::getFileType, BizConstants.FileType.EXTRACTED_AUDIO)
                        .last("LIMIT 1")
        );
        if (extracted != null) {
            return;
        }

        MeetingFile audio = new MeetingFile();
        audio.setMeetingId(meetingId);
        audio.setFileType(BizConstants.FileType.EXTRACTED_AUDIO);
        audio.setFileName(video.getFileName() + ".wav");
        audio.setFileUrl(video.getFileUrl() + ".wav");
        audio.setFileSize(video.getFileSize());
        audio.setMimeType("audio/wav");
        audio.setDurationSeconds(video.getDurationSeconds());
        audio.setFileHash(video.getFileHash());
        audio.setUploadedBy(video.getUploadedBy());
        audio.setUploadStatus(BizConstants.UploadStatus.UPLOADED);
        meetingFileMapper.insert(audio);
    }

    private void executeAsrTranscribe(Long meetingId) {
        Meeting meeting = requireMeeting(meetingId);
        AiInvocationContext previous = AiInvocationContextHolder.get();
        AiInvocationContextHolder.set(new AiInvocationContext(
                meeting.getSalesUserId(),
                meeting.getId(),
                BizConstants.JobType.ASR_TRANSCRIBE
        ));
        try {
            ensureMeetingProcessing(meeting);
            moveMeetingAnalysisStatus(meeting.getId(), BizConstants.AnalysisStatus.TRANSCRIBING);

            MeetingFile audioFile = resolveAudioFile(meeting);
            String cacheFileHash = resolveAsrCacheFileHash(meeting, audioFile);
            if (tryReuseTranscriptCache(meetingId, cacheFileHash)) {
                moveMeetingAnalysisStatus(meetingId, BizConstants.AnalysisStatus.TRANSCRIBED);
                return;
            }
            String asrFileUrl = resolveAsrFileUrl(audioFile);
            AsrResult asr = asrTranscribeService.transcribe(new AsrRequest(asrFileUrl, "auto", audioFile.getMimeType()));
            Transcript transcript = upsertTranscript(meetingId, asr);
            rebuildSegments(transcript.getId(), meetingId, asr.segments());

            moveMeetingAnalysisStatus(meetingId, BizConstants.AnalysisStatus.TRANSCRIBED);
        } finally {
            restoreAiInvocationContext(previous);
        }
    }

    private void executeLlmAnalysis(Long meetingId) {
        Meeting meeting = requireMeeting(meetingId);
        AiInvocationContext previous = AiInvocationContextHolder.get();
        AiInvocationContextHolder.set(new AiInvocationContext(
                meeting.getSalesUserId(),
                meeting.getId(),
                BizConstants.JobType.LLM_ANALYSIS
        ));
        try {
            ensureMeetingProcessing(meeting);
            moveMeetingAnalysisStatus(meetingId, BizConstants.AnalysisStatus.ANALYZING);

            Transcript transcript = transcriptMapper.selectOne(
                    new LambdaQueryWrapper<Transcript>()
                            .eq(Transcript::getMeetingId, meetingId)
                            .eq(Transcript::getStatus, "SUCCESS")
                            .orderByDesc(Transcript::getId)
                            .last("LIMIT 1")
            );
            if (transcript == null) {
                throw new BusinessException("TRANSCRIPT_NOT_FOUND", "Transcript not found for meeting: " + meetingId);
            }

            List<TranscriptSegment> segments = transcriptSegmentMapper.selectList(
                    new LambdaQueryWrapper<TranscriptSegment>()
                            .eq(TranscriptSegment::getTranscriptId, transcript.getId())
                            .orderByAsc(TranscriptSegment::getSegmentIndex)
            );
            if (tryReuseAnalysisCache(meetingId, transcript, segments, ANALYSIS_SCHEMA_VERSION)) {
                return;
            }

            PlannerSkill.PlannerOutput plannerOutput = plannerSkill.plan(
                    transcript.getFullText(),
                    segments,
                    ANALYSIS_SCHEMA_VERSION
            );

            String extractSystemPrompt = """
                    You are ExtractSkill for sales meeting analysis.
                    Return valid JSON only, without markdown.
                    Required fields: summary, customer_needs, action_items, intention_level, risk_tags, suggestions.
                    intention_level must be one of HIGH, MEDIUM, LOW.
                    action_items must be an array of objects with content, owner, deadline.
                    deadline must be YYYY-MM-DD or empty string.
                    Use planner context but rely only on transcript evidence.
                    If information is missing, use empty string or empty array. Do not fabricate facts.
                    """;
            String extractUserPrompt = buildExtractionUserPrompt(plannerOutput);

            LlmResult extractionResult = llmAnalysisService.analyze(
                    new LlmRequest(
                            extractSystemPrompt,
                            extractUserPrompt,
                            transcript.getFullText(),
                            ANALYSIS_SCHEMA_VERSION
                    )
            );

            JsonNode root = ensureObjectResult(extractionResult.structuredJson());

            VerifySkill.VerifyResult verifyResult = verifySkill.verify(
                    root,
                    transcript,
                    segments,
                    ANALYSIS_SCHEMA_VERSION
            );

            int repairCount = 0;
            List<String> repairRawOutputs = new ArrayList<>();
            while (!verifyResult.passed() && repairCount < MAX_REPAIR_ATTEMPTS) {
                RepairSkill.RepairResult repairResult = repairSkill.repair(
                        root,
                        verifyResult,
                        plannerOutput,
                        transcript,
                        segments,
                        ANALYSIS_SCHEMA_VERSION
                );
                repairRawOutputs.add(repairResult.rawOutput());
                root = mergePatchedFields(root, repairResult.patchedFields(), verifyResult.failedFields());
                verifyResult = verifySkill.verify(
                        root,
                        transcript,
                        segments,
                        ANALYSIS_SCHEMA_VERSION
                );
                repairCount++;
            }
            if (!verifyResult.passed()) {
                throw new BusinessException(
                        "LLM_ANALYSIS_VERIFY_FAILED",
                        "Analysis validation failed after repair attempts: " + verifyResult.issues()
                );
            }

            Analysis analysis = new Analysis();
            analysis.setMeetingId(meetingId);
            analysis.setTranscriptId(transcript.getId());
            analysis.setSummary(textValue(root, "summary"));
            analysis.setCustomerNeeds(textValue(root, "customer_needs"));
            analysis.setActionItems(jsonText(root.path("action_items"), "[]"));
            analysis.setIntentionLevel(normalizeIntention(textValue(root, "intention_level")));
            analysis.setRiskTags(jsonText(root.path("risk_tags"), "[]"));
            analysis.setSuggestions(textValue(root, "suggestions"));
            analysis.setRawOutput(buildAnalysisRawOutput(
                    plannerOutput,
                    extractionResult,
                    verifyResult,
                    repairCount,
                    repairRawOutputs,
                    root
            ));
            analysis.setSchemaVersion(extractionResult.schemaVersion());
            analysis.setStatus("SUCCESS");
            analysisMapper.insert(analysis);

            List<TranscriptSegment> evidenceSegments = resolveEvidenceSegments(segments, plannerOutput);
            for (TranscriptSegment segment : evidenceSegments) {
                AnalysisEvidence evidence = new AnalysisEvidence();
                evidence.setAnalysisId(analysis.getId());
                evidence.setMeetingId(meetingId);
                evidence.setFieldName("planner_evidence");
                evidence.setEvidenceText(segment.getText());
                evidence.setTranscriptSegmentId(segment.getId());
                evidence.setStartTimeMs(segment.getStartTimeMs());
                evidence.setEndTimeMs(segment.getEndTimeMs());
                analysisEvidenceMapper.insert(evidence);
            }
            for (String openQuestion : plannerOutput.openQuestions().stream().limit(3).toList()) {
                AnalysisEvidence evidence = new AnalysisEvidence();
                evidence.setAnalysisId(analysis.getId());
                evidence.setMeetingId(meetingId);
                evidence.setFieldName("open_question");
                evidence.setEvidenceText(openQuestion);
                analysisEvidenceMapper.insert(evidence);
            }

            markMeetingAnalysisSucceeded(meetingId, analysis.getIntentionLevel());
        } finally {
            restoreAiInvocationContext(previous);
        }
    }

    private boolean tryReuseTranscriptCache(Long meetingId, String fileHash) {
        Transcript cachedTranscript = findLatestSuccessfulTranscriptByFileHash(meetingId, fileHash);
        if (cachedTranscript == null) {
            return false;
        }

        Transcript transcript = copyTranscriptFromCache(meetingId, cachedTranscript);
        List<TranscriptSegment> sourceSegments = transcriptSegmentMapper.selectList(
                new LambdaQueryWrapper<TranscriptSegment>()
                        .eq(TranscriptSegment::getTranscriptId, cachedTranscript.getId())
                        .orderByAsc(TranscriptSegment::getSegmentIndex)
        );
        rebuildSegmentsFromExistingSegments(transcript.getId(), meetingId, sourceSegments);
        return true;
    }

    private Transcript findLatestSuccessfulTranscriptByFileHash(Long currentMeetingId, String fileHash) {
        if (!StringUtils.hasText(fileHash)) {
            return null;
        }

        List<MeetingFile> candidates = meetingFileMapper.selectList(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getFileHash, fileHash)
                        .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)
                        .ne(MeetingFile::getMeetingId, currentMeetingId)
                        .orderByDesc(MeetingFile::getId)
                        .last("LIMIT 200")
        );
        if (candidates.isEmpty()) {
            return null;
        }

        Set<Long> meetingIds = new LinkedHashSet<>();
        for (MeetingFile candidate : candidates) {
            if (candidate.getMeetingId() != null) {
                meetingIds.add(candidate.getMeetingId());
            }
        }
        if (meetingIds.isEmpty()) {
            return null;
        }

        return transcriptMapper.selectOne(
                new LambdaQueryWrapper<Transcript>()
                        .in(Transcript::getMeetingId, meetingIds)
                        .eq(Transcript::getStatus, "SUCCESS")
                        .orderByDesc(Transcript::getId)
                        .last("LIMIT 1")
        );
    }

    private Transcript copyTranscriptFromCache(Long meetingId, Transcript cachedTranscript) {
        Transcript target = transcriptMapper.selectOne(
                new LambdaQueryWrapper<Transcript>()
                        .eq(Transcript::getMeetingId, meetingId)
                        .last("LIMIT 1")
        );
        if (target == null) {
            target = new Transcript();
            target.setMeetingId(meetingId);
            target.setProvider(cachedTranscript.getProvider());
            target.setFullText(cachedTranscript.getFullText());
            target.setLanguage(cachedTranscript.getLanguage());
            target.setDurationSeconds(cachedTranscript.getDurationSeconds());
            target.setWordCount(cachedTranscript.getWordCount());
            target.setStatus("SUCCESS");
            transcriptMapper.insert(target);
            return transcriptMapper.selectById(target.getId());
        }

        target.setProvider(cachedTranscript.getProvider());
        target.setFullText(cachedTranscript.getFullText());
        target.setLanguage(cachedTranscript.getLanguage());
        target.setDurationSeconds(cachedTranscript.getDurationSeconds());
        target.setWordCount(cachedTranscript.getWordCount());
        target.setStatus("SUCCESS");
        transcriptMapper.updateById(target);
        return transcriptMapper.selectById(target.getId());
    }

    private void rebuildSegmentsFromExistingSegments(
            Long transcriptId,
            Long meetingId,
            List<TranscriptSegment> sourceSegments
    ) {
        transcriptSegmentMapper.delete(new LambdaQueryWrapper<TranscriptSegment>()
                .eq(TranscriptSegment::getTranscriptId, transcriptId));
        if (sourceSegments == null || sourceSegments.isEmpty()) {
            return;
        }

        for (TranscriptSegment source : sourceSegments) {
            TranscriptSegment entity = new TranscriptSegment();
            entity.setTranscriptId(transcriptId);
            entity.setMeetingId(meetingId);
            entity.setSegmentIndex(source.getSegmentIndex());
            entity.setStartTimeMs(source.getStartTimeMs());
            entity.setEndTimeMs(source.getEndTimeMs());
            entity.setText(source.getText());
            transcriptSegmentMapper.insert(entity);
        }
    }

    private boolean tryReuseAnalysisCache(
            Long meetingId,
            Transcript transcript,
            List<TranscriptSegment> targetSegments,
            String schemaVersion
    ) {
        Analysis cachedAnalysis = findLatestSuccessfulAnalysisByTranscriptHash(transcript, schemaVersion);
        if (cachedAnalysis == null) {
            return false;
        }

        Analysis copiedAnalysis = copyAnalysisFromCache(meetingId, transcript.getId(), cachedAnalysis);
        copyAnalysisEvidenceFromCache(meetingId, copiedAnalysis, cachedAnalysis, targetSegments);
        markMeetingAnalysisSucceeded(meetingId, copiedAnalysis.getIntentionLevel());
        return true;
    }

    private Analysis findLatestSuccessfulAnalysisByTranscriptHash(Transcript transcript, String schemaVersion) {
        if (transcript == null || !StringUtils.hasText(transcript.getFullText())) {
            return null;
        }

        String currentHash = sha256Hex(transcript.getFullText());
        List<Transcript> candidates = transcriptMapper.selectList(
                new LambdaQueryWrapper<Transcript>()
                        .eq(Transcript::getStatus, "SUCCESS")
                        .eq(Transcript::getFullText, transcript.getFullText())
                        .orderByDesc(Transcript::getId)
                        .last("LIMIT 20")
        );
        for (Transcript candidate : candidates) {
            if (!Objects.equals(currentHash, sha256Hex(candidate.getFullText()))) {
                continue;
            }

            Analysis analysis = analysisMapper.selectOne(
                    new LambdaQueryWrapper<Analysis>()
                            .eq(Analysis::getTranscriptId, candidate.getId())
                            .eq(Analysis::getStatus, "SUCCESS")
                            .eq(Analysis::getSchemaVersion, schemaVersion)
                            .orderByDesc(Analysis::getId)
                            .last("LIMIT 1")
            );
            if (analysis != null) {
                return analysis;
            }
        }
        return null;
    }

    private Analysis copyAnalysisFromCache(Long meetingId, Long transcriptId, Analysis cachedAnalysis) {
        Analysis copied = new Analysis();
        copied.setMeetingId(meetingId);
        copied.setTranscriptId(transcriptId);
        copied.setSummary(cachedAnalysis.getSummary());
        copied.setCustomerNeeds(cachedAnalysis.getCustomerNeeds());
        copied.setActionItems(cachedAnalysis.getActionItems());
        copied.setIntentionLevel(cachedAnalysis.getIntentionLevel());
        copied.setRiskTags(cachedAnalysis.getRiskTags());
        copied.setSuggestions(cachedAnalysis.getSuggestions());
        copied.setRawOutput(cachedAnalysis.getRawOutput());
        copied.setSchemaVersion(cachedAnalysis.getSchemaVersion());
        copied.setStatus("SUCCESS");
        analysisMapper.insert(copied);
        return analysisMapper.selectById(copied.getId());
    }

    private void copyAnalysisEvidenceFromCache(
            Long meetingId,
            Analysis copiedAnalysis,
            Analysis cachedAnalysis,
            List<TranscriptSegment> targetSegments
    ) {
        List<AnalysisEvidence> sourceEvidenceList = analysisEvidenceMapper.selectList(
                new LambdaQueryWrapper<AnalysisEvidence>()
                        .eq(AnalysisEvidence::getAnalysisId, cachedAnalysis.getId())
                        .orderByAsc(AnalysisEvidence::getId)
        );
        if (sourceEvidenceList.isEmpty()) {
            return;
        }

        Map<Integer, Long> targetSegmentIdByIndex = new HashMap<>();
        if (targetSegments != null) {
            for (TranscriptSegment targetSegment : targetSegments) {
                if (targetSegment.getSegmentIndex() != null && targetSegment.getId() != null) {
                    targetSegmentIdByIndex.put(targetSegment.getSegmentIndex(), targetSegment.getId());
                }
            }
        }

        Map<Long, Integer> sourceSegmentIndexById = new HashMap<>();
        if (cachedAnalysis.getTranscriptId() != null) {
            List<TranscriptSegment> sourceSegments = transcriptSegmentMapper.selectList(
                    new LambdaQueryWrapper<TranscriptSegment>()
                            .eq(TranscriptSegment::getTranscriptId, cachedAnalysis.getTranscriptId())
            );
            for (TranscriptSegment sourceSegment : sourceSegments) {
                if (sourceSegment.getId() != null && sourceSegment.getSegmentIndex() != null) {
                    sourceSegmentIndexById.put(sourceSegment.getId(), sourceSegment.getSegmentIndex());
                }
            }
        }

        for (AnalysisEvidence sourceEvidence : sourceEvidenceList) {
            AnalysisEvidence copiedEvidence = new AnalysisEvidence();
            copiedEvidence.setAnalysisId(copiedAnalysis.getId());
            copiedEvidence.setMeetingId(meetingId);
            copiedEvidence.setFieldName(sourceEvidence.getFieldName());
            copiedEvidence.setEvidenceText(sourceEvidence.getEvidenceText());
            copiedEvidence.setStartTimeMs(sourceEvidence.getStartTimeMs());
            copiedEvidence.setEndTimeMs(sourceEvidence.getEndTimeMs());
            if (sourceEvidence.getTranscriptSegmentId() != null) {
                Integer sourceSegmentIndex = sourceSegmentIndexById.get(sourceEvidence.getTranscriptSegmentId());
                if (sourceSegmentIndex != null) {
                    copiedEvidence.setTranscriptSegmentId(targetSegmentIdByIndex.get(sourceSegmentIndex));
                }
            }
            analysisEvidenceMapper.insert(copiedEvidence);
        }
    }

    private String resolveAsrCacheFileHash(Meeting meeting, MeetingFile audioFile) {
        if (audioFile != null && StringUtils.hasText(audioFile.getFileHash())) {
            return audioFile.getFileHash().trim().toLowerCase(Locale.ROOT);
        }
        if (meeting == null || audioFile == null) {
            return null;
        }
        if (!BizConstants.FileType.EXTRACTED_AUDIO.equals(audioFile.getFileType())
                || !"VIDEO".equals(meeting.getSourceType())) {
            return null;
        }

        MeetingFile sourceVideo = meetingFileMapper.selectOne(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getMeetingId, meeting.getId())
                        .eq(MeetingFile::getFileType, BizConstants.FileType.ORIGINAL_VIDEO)
                        .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)
                        .orderByDesc(MeetingFile::getId)
                        .last("LIMIT 1")
        );
        if (sourceVideo == null || !StringUtils.hasText(sourceVideo.getFileHash())) {
            return null;
        }
        return sourceVideo.getFileHash().trim().toLowerCase(Locale.ROOT);
    }

    private void markMeetingAnalysisSucceeded(Long meetingId, String intentionLevel) {
        Meeting updateMeeting = new Meeting();
        updateMeeting.setId(meetingId);
        updateMeeting.setStatus(BizConstants.MeetingStatus.ANALYSIS_COMPLETED);
        updateMeeting.setAnalysisStatus(BizConstants.AnalysisStatus.ANALYSIS_SUCCESS);
        updateMeeting.setIntentionLevel(intentionLevel);
        meetingMapper.updateById(updateMeeting);
    }

    private void restoreAiInvocationContext(AiInvocationContext previous) {
        if (previous == null) {
            AiInvocationContextHolder.clear();
            return;
        }
        AiInvocationContextHolder.set(previous);
    }

    private String buildExtractionUserPrompt(PlannerSkill.PlannerOutput plannerOutput) {
        String topicSummary = plannerOutput == null || plannerOutput.topics().isEmpty()
                ? "[]"
                : plannerOutput.topics().stream()
                .map(topic -> topic.topic() + " -> " + topic.evidenceSegmentIndexes())
                .toList()
                .toString();
        String openQuestions = plannerOutput == null ? "[]" : plannerOutput.openQuestions().toString();
        String evidenceIndexes = plannerOutput == null ? "[]" : plannerOutput.evidenceSegmentIndexes().toString();
        return """
                Extract structured analysis according to required schema.
                planner_topics:
                """ + topicSummary + "\n\nplanner_evidence_segment_indexes:\n"
                + evidenceIndexes + "\n\nplanner_open_questions:\n" + openQuestions;
    }

    private JsonNode ensureObjectResult(JsonNode node) {
        if (node == null || !node.isObject()) {
            throw new AiProviderException("LLM_SCHEMA_INVALID", "LLM output must be a JSON object", true);
        }
        return node.deepCopy();
    }

    private JsonNode mergePatchedFields(JsonNode original, ObjectNode patchedFields, List<String> failedFields) {
        ObjectNode merged = original != null && original.isObject()
                ? (ObjectNode) original.deepCopy()
                : objectMapper.createObjectNode();
        if (patchedFields == null || patchedFields.isEmpty() || failedFields == null || failedFields.isEmpty()) {
            return merged;
        }

        Set<String> topLevelFailed = new LinkedHashSet<>();
        for (String failedField : failedFields) {
            String topLevel = normalizeTopLevelField(failedField);
            if (topLevel != null) {
                topLevelFailed.add(topLevel);
            }
        }
        for (String field : topLevelFailed) {
            if (patchedFields.has(field)) {
                merged.set(field, patchedFields.get(field));
            }
        }
        return merged;
    }

    private String normalizeTopLevelField(String field) {
        if (field == null) {
            return null;
        }
        String normalized = field.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("action_items")) {
            return "action_items";
        }
        if (normalized.startsWith("risk_tags")) {
            return "risk_tags";
        }
        if (normalized.startsWith("summary")) {
            return "summary";
        }
        if (normalized.startsWith("customer_needs")) {
            return "customer_needs";
        }
        if (normalized.startsWith("intention_level")) {
            return "intention_level";
        }
        if (normalized.startsWith("suggestions")) {
            return "suggestions";
        }
        return null;
    }

    private List<TranscriptSegment> resolveEvidenceSegments(
            List<TranscriptSegment> allSegments,
            PlannerSkill.PlannerOutput plannerOutput
    ) {
        if (allSegments == null || allSegments.isEmpty()) {
            return List.of();
        }

        Map<Integer, TranscriptSegment> bySegmentIndex = new HashMap<>();
        for (TranscriptSegment segment : allSegments) {
            if (segment.getSegmentIndex() != null) {
                bySegmentIndex.put(segment.getSegmentIndex(), segment);
            }
        }

        List<TranscriptSegment> resolved = new ArrayList<>();
        Set<Long> uniqueSegmentIds = new LinkedHashSet<>();
        if (plannerOutput != null && plannerOutput.evidenceSegmentIndexes() != null) {
            for (Integer segmentIndex : plannerOutput.evidenceSegmentIndexes()) {
                TranscriptSegment segment = bySegmentIndex.get(segmentIndex);
                if (segment == null || segment.getId() == null) {
                    continue;
                }
                if (uniqueSegmentIds.add(segment.getId())) {
                    resolved.add(segment);
                }
                if (resolved.size() >= 5) {
                    break;
                }
            }
        }

        if (!resolved.isEmpty()) {
            return resolved;
        }
        return allSegments.stream().limit(3).toList();
    }

    private String buildAnalysisRawOutput(
            PlannerSkill.PlannerOutput plannerOutput,
            LlmResult extractionResult,
            VerifySkill.VerifyResult verifyResult,
            int repairCount,
            List<String> repairRawOutputs,
            JsonNode finalStructuredJson
    ) {
        ObjectNode root = objectMapper.createObjectNode();
        if (plannerOutput != null) {
            root.set(
                    "planner_structured",
                    plannerOutput.structuredJson() == null ? objectMapper.createObjectNode() : plannerOutput.structuredJson()
            );
            root.put("planner_raw", plannerOutput.rawOutput());
        }
        if (extractionResult != null) {
            root.put("extract_raw", extractionResult.rawOutput());
            root.put("extract_model", extractionResult.modelId());
        }
        if (verifyResult != null) {
            root.set(
                    "verify_structured",
                    verifyResult.structuredJson() == null ? objectMapper.createObjectNode() : verifyResult.structuredJson()
            );
            root.put("verify_raw", verifyResult.rawOutput());
            root.putPOJO("verify_issues", verifyResult.issues());
        }
        root.put("repair_count", repairCount);
        root.putPOJO("repair_raw_outputs", repairRawOutputs == null ? List.of() : repairRawOutputs);
        root.set("final_structured", finalStructuredJson == null ? objectMapper.createObjectNode() : finalStructuredJson);
        try {
            return objectMapper.writeValueAsString(root);
        } catch (JsonProcessingException ex) {
            return extractionResult == null ? "{}" : extractionResult.rawOutput();
        }
    }

    private Transcript upsertTranscript(Long meetingId, AsrResult asr) {
        Transcript transcript = transcriptMapper.selectOne(
                new LambdaQueryWrapper<Transcript>()
                        .eq(Transcript::getMeetingId, meetingId)
                        .last("LIMIT 1")
        );
        int wordCount = asr.fullText() == null ? 0 : asr.fullText().trim().split("\\s+").length;
        if (transcript == null) {
            transcript = new Transcript();
            transcript.setMeetingId(meetingId);
            transcript.setProvider(asr.provider());
            transcript.setFullText(asr.fullText());
            transcript.setLanguage(asr.language());
            transcript.setDurationSeconds(asr.durationSeconds());
            transcript.setWordCount(wordCount);
            transcript.setStatus("SUCCESS");
            transcriptMapper.insert(transcript);
            return transcriptMapper.selectById(transcript.getId());
        }

        transcript.setProvider(asr.provider());
        transcript.setFullText(asr.fullText());
        transcript.setLanguage(asr.language());
        transcript.setDurationSeconds(asr.durationSeconds());
        transcript.setWordCount(wordCount);
        transcript.setStatus("SUCCESS");
        transcriptMapper.updateById(transcript);
        return transcriptMapper.selectById(transcript.getId());
    }

    private void rebuildSegments(Long transcriptId, Long meetingId, List<AsrResult.Segment> segments) {
        transcriptSegmentMapper.delete(new LambdaQueryWrapper<TranscriptSegment>()
                .eq(TranscriptSegment::getTranscriptId, transcriptId));
        for (AsrResult.Segment segment : segments) {
            TranscriptSegment entity = new TranscriptSegment();
            entity.setTranscriptId(transcriptId);
            entity.setMeetingId(meetingId);
            entity.setSegmentIndex(segment.segmentIndex());
            entity.setStartTimeMs(segment.startTimeMs());
            entity.setEndTimeMs(segment.endTimeMs());
            entity.setText(segment.text());
            transcriptSegmentMapper.insert(entity);
        }
    }

    private void handleFailure(MeetingJob job, Exception ex) {
        String errorCode;
        boolean retryable;
        if (ex instanceof AiProviderException aiEx) {
            errorCode = aiEx.getErrorCode();
            retryable = aiEx.isRetryable();
        } else if (ex instanceof BusinessException businessEx) {
            errorCode = businessEx.getErrorCode();
            retryable = false;
        } else {
            errorCode = "JOB_EXECUTION_ERROR";
            retryable = true;
        }

        int currentRetry = job.getRetryCount() == null ? 0 : job.getRetryCount();
        int nextRetry = currentRetry + 1;
        int maxRetry = job.getMaxRetryCount() == null ? 3 : job.getMaxRetryCount();

        updateJobStatus(job.getId(), BizConstants.JobStatus.FAILED, errorCode, ex.getMessage(), nextRetry, retryable);
        markMeetingFailure(job.getMeetingId(), job.getJobType());

        if (retryable && nextRetry <= maxRetry) {
            updateJobStatus(job.getId(), BizConstants.JobStatus.RETRYING, errorCode, ex.getMessage(), nextRetry, retryable);
            updateJobStatus(job.getId(), BizConstants.JobStatus.PENDING, null, null, nextRetry, retryable);
        }
    }

    private void markMeetingFailure(Long meetingId, String jobType) {
        Meeting meeting = meetingMapper.selectById(meetingId);
        if (meeting == null) {
            return;
        }
        Meeting update = new Meeting();
        update.setId(meetingId);

        if (BizConstants.JobType.ASR_TRANSCRIBE.equals(jobType)) {
            update.setAnalysisStatus(BizConstants.AnalysisStatus.TRANSCRIBE_FAILED);
        } else if (BizConstants.JobType.LLM_ANALYSIS.equals(jobType)) {
            update.setAnalysisStatus(BizConstants.AnalysisStatus.ANALYSIS_FAILED);
        }

        if (BizConstants.JobType.EXTRACT_AUDIO.equals(jobType)
                || BizConstants.JobType.ASR_TRANSCRIBE.equals(jobType)
                || BizConstants.JobType.LLM_ANALYSIS.equals(jobType)) {
            if (BizConstants.MeetingStatus.PROCESSING.equals(meeting.getStatus())
                    || BizConstants.MeetingStatus.ANALYSIS_FAILED.equals(meeting.getStatus())) {
                update.setStatus(BizConstants.MeetingStatus.ANALYSIS_FAILED);
            }
        }
        meetingMapper.updateById(update);
    }

    private MeetingFile resolveAudioFile(Meeting meeting) {
        MeetingFile extracted = meetingFileMapper.selectOne(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getMeetingId, meeting.getId())
                        .eq(MeetingFile::getFileType, BizConstants.FileType.EXTRACTED_AUDIO)
                        .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)
                        .orderByDesc(MeetingFile::getId)
                        .last("LIMIT 1")
        );
        if (extracted != null) {
            return extracted;
        }
        MeetingFile originalAudio = meetingFileMapper.selectOne(
                new LambdaQueryWrapper<MeetingFile>()
                        .eq(MeetingFile::getMeetingId, meeting.getId())
                        .eq(MeetingFile::getFileType, BizConstants.FileType.ORIGINAL_AUDIO)
                        .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)
                        .orderByDesc(MeetingFile::getId)
                        .last("LIMIT 1")
        );
        if (originalAudio != null) {
            return originalAudio;
        }
        throw new BusinessException("ASR_SOURCE_AUDIO_MISSING", "No audio source found for meeting: " + meeting.getId());
    }

    private boolean isAudioReady(Meeting meeting) {
        if ("VIDEO".equals(meeting.getSourceType())) {
            return meetingFileMapper.selectCount(new LambdaQueryWrapper<MeetingFile>()
                    .eq(MeetingFile::getMeetingId, meeting.getId())
                    .eq(MeetingFile::getFileType, BizConstants.FileType.EXTRACTED_AUDIO)
                    .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)) > 0;
        }
        return meetingFileMapper.selectCount(new LambdaQueryWrapper<MeetingFile>()
                .eq(MeetingFile::getMeetingId, meeting.getId())
                .eq(MeetingFile::getFileType, BizConstants.FileType.ORIGINAL_AUDIO)
                .eq(MeetingFile::getUploadStatus, BizConstants.UploadStatus.UPLOADED)) > 0;
    }

    private boolean hasSuccessfulTranscript(Long meetingId) {
        return transcriptMapper.selectCount(new LambdaQueryWrapper<Transcript>()
                .eq(Transcript::getMeetingId, meetingId)
                .eq(Transcript::getStatus, "SUCCESS")) > 0;
    }

    private boolean hasSuccessfulAnalysis(Long meetingId) {
        return analysisMapper.selectCount(new LambdaQueryWrapper<Analysis>()
                .eq(Analysis::getMeetingId, meetingId)
                .eq(Analysis::getStatus, "SUCCESS")) > 0;
    }

    private void ensureMeetingProcessing(Meeting meeting) {
        if (BizConstants.MeetingStatus.DRAFT.equals(meeting.getStatus())
                || BizConstants.MeetingStatus.ANALYSIS_FAILED.equals(meeting.getStatus())) {
            Meeting update = new Meeting();
            update.setId(meeting.getId());
            update.setStatus(BizConstants.MeetingStatus.PROCESSING);
            meetingMapper.updateById(update);
        }
    }

    private void moveMeetingAnalysisStatus(Long meetingId, String analysisStatus) {
        Meeting update = new Meeting();
        update.setId(meetingId);
        update.setAnalysisStatus(analysisStatus);
        meetingMapper.updateById(update);
    }

    private void updateJobStatus(
            Long jobId,
            String status,
            String errorCode,
            String errorMessage,
            Integer retryCount,
            Boolean retryable
    ) {
        MeetingJob update = new MeetingJob();
        update.setId(jobId);
        update.setStatus(status);
        if (errorCode != null || Objects.equals(status, BizConstants.JobStatus.SUCCESS)) {
            update.setErrorCode(errorCode);
        }
        if (errorMessage != null || Objects.equals(status, BizConstants.JobStatus.SUCCESS)) {
            update.setErrorMessage(errorMessage);
        }
        if (retryCount != null) {
            update.setRetryCount(retryCount);
        }
        if (retryable != null) {
            update.setRetryable(retryable);
        }
        meetingJobMapper.updateById(update);
    }

    private Meeting requireMeeting(Long meetingId) {
        Meeting meeting = meetingMapper.selectById(meetingId);
        if (meeting == null) {
            throw new BusinessException("MEETING_NOT_FOUND", "Meeting not found: " + meetingId);
        }
        return meeting;
    }

    private String textValue(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        return value.asText(null);
    }

    private String normalizeIntention(String intention) {
        if (intention == null) {
            return "MEDIUM";
        }
        String upper = intention.trim().toUpperCase();
        if ("HIGH".equals(upper) || "LOW".equals(upper) || "MEDIUM".equals(upper)) {
            return upper;
        }
        return "MEDIUM";
    }

    private String jsonText(JsonNode node, String fallback) {
        try {
            if (node == null || node.isMissingNode() || node.isNull()) {
                return fallback;
            }
            return objectMapper.writeValueAsString(node);
        } catch (JsonProcessingException ex) {
            return fallback;
        }
    }

    private String sha256Hex(String value) {
        if (value == null) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException("SHA256_UNAVAILABLE", "SHA-256 algorithm not available");
        }
    }

    private String resolveAsrFileUrl(MeetingFile audioFile) {
        String fileUrl = audioFile.getFileUrl();
        if (!minioStorageService.isMinioUrl(fileUrl)) {
            return fileUrl;
        }
        byte[] bytes = minioStorageService.readAllBytes(fileUrl);
        String mimeType = StringUtils.hasText(audioFile.getMimeType())
                ? audioFile.getMimeType().trim()
                : "application/octet-stream";
        return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }
}



