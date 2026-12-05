package io.github.chipsking.talentforecast.data.domain;

/**
 * 标识下游瞬时故障，Worker 需先退回 QUEUED 再重抛以交由 RocketMQ 重试。
 */
public class TransientIngestionException extends RuntimeException {

    public TransientIngestionException(String message) {
        super(message);
    }

    public TransientIngestionException(String message, Throwable cause) {
        super(message, cause);
    }
}
