package com.handymanhub.passport.dto;

import com.handymanhub.passport.service.PassportName;
import jakarta.validation.constraints.NotNull;

/** name: FULL for the account's full name, FIRST for the first name only. */
public record IssuePassportRequestDto(@NotNull PassportName.Form name) {}
