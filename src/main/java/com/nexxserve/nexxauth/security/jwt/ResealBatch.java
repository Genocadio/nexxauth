package com.nexxserve.nexxauth.security.jwt;

/** One page of a reseal pass: how many values changed, and whether more pages follow. */
public record ResealBatch(int resealed, boolean more) {
}
