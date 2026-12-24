package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.dto.request.UpdateOrganisationTemplatesRequest;
import com.nexxserve.nexxauth.dto.response.OrganisationTemplatesResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationTemplatesResponse.EmailTemplate;
import com.nexxserve.nexxauth.dto.response.OrganisationTemplatesResponse.SmsTemplate;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateChannelRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.FlowChannelResponse;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.FlowMessageContent;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.FlowResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.util.HashMap;
import java.util.Map;

/**
 * The email and SMS texts of an organisation's nexxnotify flow, as edited in
 * the portal. Reading never fails: defaults stand in for whatever nexxnotify
 * cannot provide.
 */
@Service
public class NexxnotifyTemplates {

    private static final Logger log = LoggerFactory.getLogger(NexxnotifyTemplates.class);

    private final NexxnotifyClient client;

    public NexxnotifyTemplates(NexxnotifyClient client) {
        this.client = client;
    }

    public OrganisationTemplatesResponse get(Organisation organisation) {
        if (organisation == null || organisation.getId() == null) {
            throw new IllegalArgumentException("Organisation is required");
        }
        String flowId = NexxnotifyClient.organisationFlowId(organisation);
        Defaults defaults = Defaults.of(organisation);
        if (!client.isConfigured()) {
            return defaults.response(flowId);
        }
        try {
            FlowResponse flow = client.fetchFlow(flowId);
            if (flow != null && flow.channels() != null) {
                return fromFlow(flowId, flow, defaults);
            }
        } catch (HttpClientErrorException.NotFound e) {
            log.info("Flow {} not found; provisioning for org {}", flowId, organisation.getSlug());
            client.ensureOrganisationFlow(organisation, organisation.isPhoneCanLogin());
        } catch (Exception e) {
            log.warn("Failed to fetch templates from nexxnotify for flow {}: {}", flowId, e.getMessage());
        }
        return defaults.response(flowId);
    }

    /** The flow's texts, with defaults for any channel or field it lacks. */
    private static OrganisationTemplatesResponse fromFlow(String flowId, FlowResponse flow, Defaults defaults) {
        EmailTemplate email = defaults.email();
        SmsTemplate sms = defaults.sms();
        for (FlowChannelResponse ch : flow.channels()) {
            FlowMessageContent content = ch.default_content() != null
                    ? ch.default_content() : new FlowMessageContent(null, null, null);
            boolean enabled = ch.enabled() == null || ch.enabled();
            if ("email".equalsIgnoreCase(ch.channel())) {
                email = new EmailTemplate(enabled, orDefault(content.subject(), defaults.emailSubject()),
                        orDefault(content.body(), defaults.emailBody()), orDefault(content.html(), defaults.emailHtml()));
            } else if ("sms".equalsIgnoreCase(ch.channel())) {
                sms = new SmsTemplate(enabled, orDefault(content.body(), defaults.smsBody()));
            }
        }
        return new OrganisationTemplatesResponse(flowId, email, sms);
    }

    /** Saves the given texts (null fields are left as they are) and returns the result. */
    public OrganisationTemplatesResponse update(Organisation organisation, UpdateOrganisationTemplatesRequest request) {
        if (!client.isConfigured()) {
            throw new IllegalStateException("The notification service is not configured");
        }
        if (organisation == null || organisation.getId() == null) {
            throw new IllegalArgumentException("Organisation is required");
        }
        client.ensureOrganisationFlow(organisation, true);
        String flowId = NexxnotifyClient.organisationFlowId(organisation);

        if (request.emailSubject() != null || request.emailBody() != null || request.emailHtml() != null) {
            Map<String, Object> content = new HashMap<>();
            if (request.emailSubject() != null) content.put("subject", request.emailSubject());
            if (request.emailBody() != null) content.put("body", request.emailBody());
            if (request.emailHtml() != null) content.put("html", request.emailHtml());
            save(flowId, "email", content);
        }
        if (request.smsBody() != null) {
            save(flowId, "sms", Map.of("body", request.smsBody()));
        }
        return get(organisation);
    }

    private void save(String flowId, String channel, Map<String, Object> content) {
        String label = channel.equals("sms") ? "SMS" : channel;
        try {
            client.upsertChannel(flowId, CreateChannelRequest.withContent(channel, content));
            log.info("Updated {} template for flow {}", label, flowId);
        } catch (Exception e) {
            log.warn("Failed to update {} channel for flow {}: {}", label, flowId, e.getMessage());
            throw new IllegalStateException("Failed to update " + label + " template in notification service: "
                    + e.getMessage(), e);
        }
    }

    private static String orDefault(String value, String fallback) {
        return value != null ? value : fallback;
    }

    /** Built-in texts of an organisation, used until it saves its own. */
    private record Defaults(String emailSubject, String emailBody, String emailHtml, String smsBody,
                            boolean smsEnabled) {

        static Defaults of(Organisation organisation) {
            String name = NexxnotifyClient.displayName(organisation);
            String html = "<div style=\"font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 32px 24px; background-color: #ffffff; border-radius: 8px; border: 1px solid #e2e8f0;\">\n" +
                    "  <h2 style=\"color: #0f172a; margin-top: 0; font-size: 20px; font-weight: 600;\">" + name + " Verification</h2>\n" +
                    "  <p style=\"color: #475569; font-size: 15px; line-height: 1.5; margin-bottom: 24px;\">Use the verification code below to complete your sign-in or verification request:</p>\n" +
                    "  <div style=\"background-color: #f1f5f9; border-radius: 6px; padding: 16px 24px; text-align: center; margin: 24px 0;\">\n" +
                    "    <span style=\"font-family: monospace; font-size: 32px; font-weight: 700; letter-spacing: 6px; color: #0f172a;\">{{code}}</span>\n" +
                    "  </div>\n" +
                    "  <p style=\"color: #64748b; font-size: 13px; line-height: 1.5;\">This code will expire in 10 minutes. If you did not make this request, you can safely ignore this email.</p>\n" +
                    "</div>";
            return new Defaults("Your " + name + " verification code",
                    "Your " + name + " verification code is {{code}}.",
                    html,
                    "Your " + name + " verification code is: {{code}}.",
                    organisation.isPhoneCanLogin());
        }

        EmailTemplate email() {
            return new EmailTemplate(true, emailSubject, emailBody, emailHtml);
        }

        SmsTemplate sms() {
            return new SmsTemplate(smsEnabled, smsBody);
        }

        OrganisationTemplatesResponse response(String flowId) {
            return new OrganisationTemplatesResponse(flowId, email(), sms());
        }
    }
}
