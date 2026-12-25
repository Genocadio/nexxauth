package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationStatus;

/**
 * What nexxnotify said about a send that went out: its id, and whether the
 * provider already confirmed delivery or only accepted the message.
 */
public record SendReceipt(String sendId, NotificationStatus status) {
}
