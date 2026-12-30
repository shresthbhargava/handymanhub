package com.handymanhub.passport.dto;

/** In the body, not the URL, so that the pid stays out of the proxy's access log. */
public record PassportStatusRequestDto(String pid) {}
