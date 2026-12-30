package com.handymanhub.scoring;

/**
 * How much assessed work a worker has in one trade, without any score: the
 * items that count towards competency (the same ones as
 * {@link TradeCompetency#evidenceCount()}) and how many distinct mentors
 * approved them. safetyCapped is the trade's "Supervised only" safety cap.
 */
public record TradeEvidenceCount(Long tradeId, String tradeCode, int items, int mentors, boolean safetyCapped) {}
