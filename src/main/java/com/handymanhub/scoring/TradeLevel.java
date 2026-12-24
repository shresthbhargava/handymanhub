package com.handymanhub.scoring;

/** tradeScore is null when no task has enough evidence. */
public record TradeLevel(Double tradeScore, Level level, boolean safetyCapped) {}
