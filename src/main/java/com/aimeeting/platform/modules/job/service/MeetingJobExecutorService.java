package com.aimeeting.platform.modules.job.service;

public interface MeetingJobExecutorService {

    JobExecutionResult executeJob(Long jobId);
}
