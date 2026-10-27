package cn.saodg.api;

import cn.saodg.domain.reward.ConfirmedFact;

/** Receivers MUST durably deduplicate fact.id before counters or payments. */
@FunctionalInterface
public interface ConfirmedFactSink {
    boolean deliver(ConfirmedFact fact) throws Exception;
}
