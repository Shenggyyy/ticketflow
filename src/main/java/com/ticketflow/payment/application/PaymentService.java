package com.ticketflow.payment.application;

import com.ticketflow.payment.infrastructure.PaymentMapper;
import com.ticketflow.shared.api.ApiException;
import java.time.*;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Profile("infrastructure")
public class PaymentService implements PaymentAttempts {
    private final PaymentMapper payments;
    public PaymentService(PaymentMapper payments) { this.payments=payments; }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public long begin(long userId,long orderId,long amountMinor,String currency,String key,String hash,Instant now) {
        var row=new PaymentMapper.AttemptRow(); row.userId=userId; row.orderId=orderId; row.amountMinor=amountMinor; row.currency=currency;
        row.providerReference=UUID.randomUUID().toString(); row.idempotencyKey=key; row.requestHash=hash; row.createdAt=LocalDateTime.ofInstant(now,ZoneOffset.UTC);
        payments.insert(row); return row.id;
    }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void finish(long attemptId,PaymentGateway.Outcome outcome) { if(payments.finish(attemptId,outcome.name())!=1) throw new IllegalStateException("Payment transition invariant failed"); }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public void recordSuccess(long orderId,long attemptId) { payments.success(orderId,attemptId); }
    @Override @Transactional(propagation=Propagation.MANDATORY)
    public Long successful(long orderId) { return payments.successful(orderId); }
    @Override public Attempt read(long userId,long attemptId) {
        var row=payments.find(attemptId); if(row==null || row.userId!=userId) throw ApiException.hidden();
        return new Attempt(row.id.toString(),Long.toString(row.orderId),row.status,Long.toString(row.amountMinor),row.currency,row.provider,row.providerReference,row.createdAt.toInstant(ZoneOffset.UTC));
    }
}
