package com.arcane.worker.kafka.consumer;

public class WorkerJobFailure extends RuntimeException {
    private final FailureAction notifyFailure;

    public WorkerJobFailure(Exception cause, FailureAction notifyFailure) {
        super(cause);
        this.notifyFailure = notifyFailure;
    }

    public void notifyFailure() {
        try {
            notifyFailure.run();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Kafka failure notification interrupted", interrupted);
        } catch (Exception failure) {
            throw new IllegalStateException("Kafka failure notification failed", failure);
        }
    }

    @FunctionalInterface
    public interface FailureAction {
        void run() throws Exception;
    }
}
