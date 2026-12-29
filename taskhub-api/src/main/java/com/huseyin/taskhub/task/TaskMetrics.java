package com.huseyin.taskhub.task;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** {@code taskhub_tasks_created_total} (SPEC § Session 5). Counts after the commit, so a rollback counts nothing. */
@Component
class TaskMetrics {

    private final Counter created;

    TaskMetrics(MeterRegistry meters) {
        this.created = Counter.builder("taskhub.tasks.created")
                .description("Tasks created")
                .register(meters);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onTaskChanged(TaskChangedEvent change) {
        if (change.type() == TaskChangedEvent.Type.CREATED) {
            created.increment();
        }
    }
}
