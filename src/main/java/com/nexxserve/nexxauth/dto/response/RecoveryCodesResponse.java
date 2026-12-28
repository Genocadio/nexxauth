package com.nexxserve.nexxauth.dto.response;

import java.util.List;

/** Recovery codes, each good for one sign-in instead of an app code. Shown once: only hashes are kept. */
public record RecoveryCodesResponse(List<String> codes) {
}
