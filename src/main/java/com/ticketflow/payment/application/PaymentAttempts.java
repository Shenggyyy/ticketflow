package com.ticketflow.payment.application;

import java.time.Instant;

public interface PaymentAttempts {
    record Attempt(String id,String orderId,String status,String amountMinor,String currency,String provider,String providerReference,Instant createdAt) { }
    long begin(long userId,long orderId,long amountMinor,String currency,String key,String hash,Instant now);
    void finish(long attemptId,PaymentGateway.Outcome outcome);
    void recordSuccess(long orderId,long attemptId);
    Long successful(long orderId);
    Attempt read(long userId,long attemptId);
}
