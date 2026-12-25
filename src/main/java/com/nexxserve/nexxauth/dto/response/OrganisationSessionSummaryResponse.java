package com.nexxserve.nexxauth.dto.response;

/** Counts over the sessions a list would show: all of them, the active ones, and the users they belong to. */
public record OrganisationSessionSummaryResponse(long total, long active, long users) {
}
