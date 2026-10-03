package com.ticketflow.payment.application;

/** Local simulator contract; no external funds or network calls. */
public interface PaymentGateway {
    enum Outcome { SUCCEEDED, FAILED }
    Outcome simulate(long amountMinor,String currency,Outcome requested);
}
