package com.nexxserve.nexxauth.controller.system;

import com.nexxserve.nexxauth.dto.request.EnabledRequest;
import com.nexxserve.nexxauth.dto.request.NotifyProfileRequest;
import com.nexxserve.nexxauth.dto.request.NotifyTestSendRequest;
import com.nexxserve.nexxauth.entity.LogCategory;
import com.nexxserve.nexxauth.entity.LogLevel;
import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import com.nexxserve.nexxauth.security.system.SystemOwnerPrincipal;
import com.nexxserve.nexxauth.service.audit.AuthAuditService;
import com.nexxserve.nexxauth.service.notify.NexxnotifyAdminApi;
import jakarta.validation.Valid;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * NexxNotify's shared setup (provider accounts and channels for every
 * platform), for the system owner only. NexxNotify's own error answers are
 * passed through so the console can show why a change was refused.
 */
@RestController
@RequestMapping("/system/services/nexxnotify")
public class SystemNexxnotifyController {

    private final NexxnotifyAdminApi nexxnotify;
    private final AuthAuditService audit;

    public SystemNexxnotifyController(NexxnotifyAdminApi nexxnotify, AuthAuditService audit) {
        this.nexxnotify = nexxnotify;
        this.audit = audit;
    }

    @GetMapping("/config")
    public ResponseEntity<?> config() {
        return relay(nexxnotify::config);
    }

    @PutMapping("/channels/{channel}")
    public ResponseEntity<?> setChannel(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                        @PathVariable NotifyChannel channel,
                                        @Valid @RequestBody EnabledRequest request) {
        return change(owner, "channel " + channel.apiName() + (request.enabled() ? " on" : " off"),
                () -> nexxnotify.setChannel(channel, request.enabled()));
    }

    @PostMapping("/profiles")
    public ResponseEntity<?> saveProfile(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                         @Valid @RequestBody NotifyProfileRequest request) {
        return change(owner, "profile " + request.channel().apiName() + "/" + request.provider() + " saved",
                () -> nexxnotify.saveProfile(request));
    }

    @DeleteMapping("/profiles/{id}")
    public ResponseEntity<?> deleteProfile(@AuthenticationPrincipal SystemOwnerPrincipal owner,
                                           @PathVariable String id) {
        return change(owner, "profile " + id + " deleted", () -> nexxnotify.deleteProfile(id));
    }

    @PostMapping("/test-send")
    public ResponseEntity<?> testSend(@Valid @RequestBody NotifyTestSendRequest request) {
        return relay(() -> nexxnotify.testSend(request));
    }

    private ResponseEntity<?> relay(Supplier<Map<?, ?>> call) {
        try {
            return ResponseEntity.ok(call.get());
        } catch (RestClientResponseException e) {
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON)
                    .body(e.getResponseBodyAsString());
        } catch (RestClientException unreachable) {
            throw new ServiceUnavailableException("NexxNotify could not be reached");
        }
    }

    /** Relays a change and records it in the audit log once NexxNotify has accepted it. */
    private ResponseEntity<?> change(SystemOwnerPrincipal owner, String detail, Supplier<Map<?, ?>> call) {
        ResponseEntity<?> response = relay(call);
        if (response.getStatusCode().is2xxSuccessful()) {
            audit.logPersisted(LogLevel.WARN, LogCategory.CONFIG, AuthAuditService.SYSTEM_NEXXNOTIFY_CHANGED,
                    owner.auditName(), null, null, detail);
        }
        return response;
    }
}
