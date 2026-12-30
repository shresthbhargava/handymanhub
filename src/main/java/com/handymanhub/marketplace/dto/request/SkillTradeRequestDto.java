package com.handymanhub.marketplace.dto.request;

/**
 * tradeId null takes the skill's trade away, but it must be said: a body that
 * leaves the key out is refused.
 */
public class SkillTradeRequestDto {

    private Long tradeId;
    private boolean given;

    // Jackson calls this for an explicit null too, and not for a missing key.
    public void setTradeId(Long tradeId) {
        this.tradeId = tradeId;
        this.given = true;
    }

    public Long getTradeId()  { return tradeId; }

    public boolean given()    { return given; }
}
