package com.handymanhub.passport.token;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/** One trade on a passport: its code, the counted items and the distinct mentors who approved them. */
@JsonPropertyOrder({"trade", "items", "mentors"})
public record PassportTrade(String trade, int items, int mentors) {}
