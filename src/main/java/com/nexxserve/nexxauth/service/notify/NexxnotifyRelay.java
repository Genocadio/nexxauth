package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.exception.ServiceUnavailableException;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Passes a NexxNotify admin answer on to the console. NexxNotify's own refusals
 * (bad input, unknown profile) go through so the console can show why; a
 * refusal of nexxauth's own credentials becomes a 503, because a 401 or 403
 * passed on would read as the console user's session ending or lacking rights.
 */
public final class NexxnotifyRelay {

    static final String CREDENTIALS_REFUSED = "NexxNotify refused nexxauth's credentials: "
            + "check that NEXXNOTIFY_PRIVATE_KEY and NEXXNOTIFY_API_KEY match NexxNotify's settings";

    private NexxnotifyRelay() {
    }

    public static ResponseEntity<?> relay(Supplier<? extends Map<?, ?>> call) {
        try {
            return ResponseEntity.ok(call.get());
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 401 || status == 403) {
                throw new ServiceUnavailableException(CREDENTIALS_REFUSED);
            }
            return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON)
                    .body(e.getResponseBodyAsString());
        } catch (RestClientException unreachable) {
            throw new ServiceUnavailableException("NexxNotify could not be reached");
        }
    }
}
