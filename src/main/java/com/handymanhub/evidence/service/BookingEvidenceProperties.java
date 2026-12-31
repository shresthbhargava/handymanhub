package com.handymanhub.evidence.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

/**
 * app.booking-evidence.consent-versions: the consent versions whose text covers
 * photos of a booked job (empty, the default: nobody can add one).
 */
@ConfigurationProperties("app.booking-evidence")
public record BookingEvidenceProperties(@DefaultValue List<String> consentVersions) {
}
