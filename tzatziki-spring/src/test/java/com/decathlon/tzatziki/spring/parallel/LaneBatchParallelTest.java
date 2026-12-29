package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.Lane;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.scope.context.JobSynchronizationManager;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.core.step.StepExecution;

import static org.assertj.core.api.Assertions.assertThat;

class LaneBatchParallelTest {

    @Test
    void the_executions_having_the_same_id_in_two_lanes_have_their_own_context() {
        LaneBatch.install();
        StepExecution first = execution();
        StepExecution second = execution();
        assertThat(first).isEqualTo(second);

        StepContext firstContext;
        try (Lane.Binding ignored = Lane.bind(1)) {
            firstContext = StepSynchronizationManager.register(first);
            assertThat(StepSynchronizationManager.register(first)).isSameAs(firstContext);
            StepSynchronizationManager.close();
            JobSynchronizationManager.register(first.getJobExecution());
        }
        try (Lane.Binding ignored = Lane.bind(2)) {
            assertThat(StepSynchronizationManager.register(second)).isNotSameAs(firstContext);
            assertThat(StepSynchronizationManager.getContext().getStepExecution()).isSameAs(second);
            StepSynchronizationManager.close();
            JobSynchronizationManager.register(second.getJobExecution());
            assertThat(JobSynchronizationManager.getContext().getJobExecution()).isSameAs(second.getJobExecution());
            JobSynchronizationManager.close();
        }
        try (Lane.Binding ignored = Lane.bind(1)) {
            // closing the one of the other lane had no effect
            assertThat(StepSynchronizationManager.getContext()).isSameAs(firstContext);
            StepSynchronizationManager.close();
            JobSynchronizationManager.close();
        }
    }

    private static StepExecution execution() {
        return new StepExecution(1, "step", new JobExecution(1, new JobInstance(1, "job"), new JobParameters()));
    }
}
