package com.nexxserve.nexxauth.controller.integration;

import com.nexxserve.nexxauth.service.notify.StatusCallbackService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where nexxnotify pushes delivery reports. Not a tenant API: it is
 * authenticated by nexxnotify's HMAC signature over the exact body, not by a
 * token. Answers 204 for every authentic report, even one it ignores.
 */
@RestController
public class NexxnotifyCallbackController {

    private final StatusCallbackService callbacks;

    public NexxnotifyCallbackController(StatusCallbackService callbacks) {
        this.callbacks = callbacks;
    }

    @PostMapping("/integrations/nexxnotify/delivery-status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deliveryStatus(@RequestHeader(name = "X-Nexxnotify-Timestamp", required = false) String timestamp,
                               @RequestHeader(name = "X-Nexxnotify-Signature", required = false) String signature,
                               @RequestBody byte[] body) {
        callbacks.receive(timestamp, signature, body);
    }
}
