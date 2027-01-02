package com.handymanhub.identity.dto.response;

/** A customer's own account: only ever shown to that customer. */
public record AccountDto(String name, String email) {}
