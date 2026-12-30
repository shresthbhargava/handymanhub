package com.handymanhub.passport.dto;

/** "current" or "not_current", and nothing else. */
public record PassportStatusDto(String status) {

    public static final PassportStatusDto CURRENT = new PassportStatusDto("current");
    public static final PassportStatusDto NOT_CURRENT = new PassportStatusDto("not_current");
}
