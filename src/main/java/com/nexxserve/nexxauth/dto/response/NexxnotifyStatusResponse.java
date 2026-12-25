package com.nexxserve.nexxauth.dto.response;

/**
 * Whether codes and links can be sent: {@code configured} when a nexxnotify URL
 * is set, {@code available} when it also answers its health check.
 */
public record NexxnotifyStatusResponse(boolean configured, boolean available) {
}
