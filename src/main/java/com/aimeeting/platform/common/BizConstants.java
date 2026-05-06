package com.aimeeting.platform.common;

public final class BizConstants {

    private BizConstants() {
    }

    public static final class MeetingStatus {
        public static final String DRAFT = "DRAFT";
        public static final String PROCESSING = "PROCESSING";
        public static final String ANALYSIS_COMPLETED = "ANALYSIS_COMPLETED";
        public static final String ANALYSIS_FAILED = "ANALYSIS_FAILED";
        public static final String CONFIRMED = "CONFIRMED";
        public static final String CRM_SYNCED = "CRM_SYNCED";

        private MeetingStatus() {
        }
    }

    public static final class AnalysisStatus {
        public static final String NOT_STARTED = "NOT_STARTED";
        public static final String TRANSCRIBING = "TRANSCRIBING";
        public static final String TRANSCRIBED = "TRANSCRIBED";
        public static final String ANALYZING = "ANALYZING";
        public static final String ANALYSIS_SUCCESS = "ANALYSIS_SUCCESS";
        public static final String TRANSCRIBE_FAILED = "TRANSCRIBE_FAILED";
        public static final String ANALYSIS_FAILED = "ANALYSIS_FAILED";

        private AnalysisStatus() {
        }
    }

    public static final class CrmSyncStatus {
        public static final String NOT_SYNCED = "NOT_SYNCED";
        public static final String SYNCING = "SYNCING";
        public static final String SYNC_SUCCESS = "SYNC_SUCCESS";
        public static final String SYNC_FAILED = "SYNC_FAILED";
        public static final String RETRYING = "RETRYING";

        private CrmSyncStatus() {
        }
    }

    public static final class JobType {
        public static final String EXTRACT_AUDIO = "EXTRACT_AUDIO";
        public static final String ASR_TRANSCRIBE = "ASR_TRANSCRIBE";
        public static final String LLM_ANALYSIS = "LLM_ANALYSIS";
        public static final String CRM_SYNC = "CRM_SYNC";

        private JobType() {
        }
    }

    public static final class JobStatus {
        public static final String PENDING = "PENDING";
        public static final String RUNNING = "RUNNING";
        public static final String SUCCESS = "SUCCESS";
        public static final String FAILED = "FAILED";
        public static final String RETRYING = "RETRYING";

        private JobStatus() {
        }
    }

    public static final class OutboxEventType {
        public static final String JOB_EXECUTE = "JOB_EXECUTE";
        public static final String JOB_DLQ = "JOB_DLQ";

        private OutboxEventType() {
        }
    }

    public static final class OutboxStatus {
        public static final String NEW = "NEW";
        public static final String SENT = "SENT";
        public static final String FAILED = "FAILED";

        private OutboxStatus() {
        }
    }

    public static final class FileType {
        public static final String ORIGINAL_AUDIO = "ORIGINAL_AUDIO";
        public static final String ORIGINAL_VIDEO = "ORIGINAL_VIDEO";
        public static final String EXTRACTED_AUDIO = "EXTRACTED_AUDIO";

        private FileType() {
        }
    }

    public static final class UploadStatus {
        public static final String UPLOADED = "UPLOADED";

        private UploadStatus() {
        }
    }
}
