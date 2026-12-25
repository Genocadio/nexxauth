package com.nexxserve.nexxauth.service.notify;

import java.util.List;
import java.util.Map;

/** Request and response bodies of the nexxnotify HTTP API (snake_case on the wire). */
public final class NexxnotifyApi {

    private NexxnotifyApi() {
    }

    /** {@code POST /flows}. */
    public record CreateFlowRequest(String id, String name, boolean active,
                                    InputContract input, List<CreateChannelRequest> channels) {
    }

    public record InputContract(boolean allows_content, boolean allows_variables,
                                Map<String, Object> variables) {
    }

    /** A flow channel; also the body of {@code POST /flows/{id}/channels}, which upserts it. */
    public record CreateChannelRequest(String channel, Boolean enabled, Boolean uses_template,
                                       String template_name, List<String> template_param_order,
                                       Map<String, Object> default_content,
                                       List<String> required_variables,
                                       Map<String, Object> channel_config) {

        /** An enabled channel that sends {@code content} as is (no provider template). */
        public static CreateChannelRequest withContent(String channel, Map<String, Object> content) {
            return new CreateChannelRequest(channel, true, false, null, null, content, List.of(), Map.of());
        }
    }

    /** {@code GET /flows/{id}}. */
    public record FlowResponse(String id, String name, Boolean active, List<FlowChannelResponse> channels) {
    }

    public record FlowChannelResponse(String id, String channel, Boolean enabled,
                                      Boolean uses_template, String template_name,
                                      List<String> template_param_order,
                                      FlowMessageContent default_content,
                                      List<String> required_variables,
                                      Map<String, Object> channel_config) {
    }

    public record FlowMessageContent(String subject, String body, String html) {
    }

    /** {@code POST /send}; {@code GET /sends/{id}} answers with the same shape. The {@code id} doubles as the idempotency key in nexxnotify. */
    public record SendRequest(String flow_id, String id, String tenant_id, Map<String, Object> variables,
                              List<Map<String, Object>> receivers) {
    }

    public record SendResponse(String id, String status, List<SendResult> results) {
    }

    /** One receiver on one channel. {@code error_code} is set when {@code status} is {@code failed}. */
    public record SendResult(String receiver, String channel, String status, String error, String error_code) {
    }

    /** A status change nexxnotify pushes to nexxauth's callback (see docs/NEXXNOTIFY_DELIVERY_STATUS.md). */
    public record StatusCallback(String type, String send_id, String tenant_id, String channel, String receiver,
                                 String status, String error_code, String occurred_at) {
    }
}
