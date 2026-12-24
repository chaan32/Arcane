package com.arcane.worker.kafka.consumer;

/** 작업 중 메모리가 부족했을 때. 같은 작업을 다시 돌려도 같은 결과라서 재시도하지 않고 실패로 알린다. */
public class WorkerResourceExhausted extends WorkerJobFailure {
    public WorkerResourceExhausted(Exception cause, FailureAction notifyFailure) {
        super(cause, notifyFailure);
    }
}
