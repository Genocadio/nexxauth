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
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * The email and SMS texts of an organisation's nexxnotify flow, as edited in
 * the portal. Reading never fails: defaults stand in for whatever nexxnotify
 * cannot provide.
 */
@Service
public class NexxnotifyTemplates {

    private static final Logger log = LoggerFactory.getLogger(NexxnotifyTemplates.class);

    /**
     * The texts flows were created with before messages said what they are
     * for ("Your X verification code is {{code}}"), with any organisation
     * name: a channel still on them gets the new default; an edited one is
     * left alone.
     */
    private static final Pattern OLD_SUBJECT = Pattern.compile("Your .+ verification code");
    private static final Pattern OLD_TEXT = Pattern.compile("Your .+ verification code is:? \\{\\{code}}\\.");
    private static final Pattern OLD_HTML = Pattern.compile(
            "<p>Your .+ verification code is <strong>\\{\\{code}}</strong>\\.</p>"
            + "|(?s).*Use the verification code below to complete your sign-in or verification request:.*"
            + "This code will expire in 10 minutes\\. If you did not make this request, you can safely ignore this email\\..*");

    private final NexxnotifyClient client;
    /** Flows already checked by this process: each is looked at once. */
    private final Set<String> checked = ConcurrentHashMap.newKeySet();

    public NexxnotifyTemplates(NexxnotifyClient client) {
        this.client = client;
    }

    /**
     * Moves the organisation's flow from the old one-size texts to the
     * per-purpose default, channel by channel, unless the organisation edited
     * that channel. Once per flow per process; never fails a send.
     */
    public void upgradeOldDefaults(Organisation organisation) {
        if (!client.isConfigured() || organisation == null || organisation.getId() == null) {
            return;
        }
        String flowId = NexxnotifyClient.organisationFlowId(organisation);
        if (!checked.add(flowId)) {
            return;
        }
        try {
            FlowResponse flow = client.fetchFlow(flowId);
            if (flow == null || flow.channels() == null) {
                return;
            }
            for (FlowChannelResponse channel : flow.channels()) {
                FlowMessageContent content = channel.default_content();
                if (content == null) {
                    continue;
                }
                if ("email".equalsIgnoreCase(channel.channel()) && oldEmail(content)) {
                    client.upsertChannel(flowId, NexxnotifyMessages.emailChannel());
                    log.info("Updated flow {} email to the per-purpose texts", flowId);
                } else if ("sms".equalsIgnoreCase(channel.channel()) && old(OLD_TEXT, content.body())) {
                    client.upsertChannel(flowId, NexxnotifyMessages.smsChannel(organisation));
                    log.info("Updated flow {} SMS to the per-purpose texts", flowId);
                }
            }
        } catch (HttpClientErrorException.NotFound e) {
            // Created with the new texts at its first send.
            log.debug("Flow {} not created yet", flowId);
        } catch (Exception e) {
            checked.remove(flowId);
            log.warn("Could not check flow {} for old texts: {}", flowId, e.getMessage());
        }
    }

    static boolean oldEmail(FlowMessageContent content) {
        return old(OLD_SUBJECT, content.subject()) && old(OLD_TEXT, content.body()) && old(OLD_HTML, content.html());
    }

    /** Missing, or exactly the old default. */
    private static boolean old(Pattern pattern, String value) {
        return value == null || pattern.matcher(value).matches();
    }

    public OrganisationTemplatesResponse get(Organisation organisation) {
        if (organisation == null || organisation.getId() == null) {
            throw new IllegalArgumentException("Organisation is required");
        }
        upgradeOldDefaults(organisation);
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
            return new Defaults(AuthMessages.SUBJECT_TEMPLATE, AuthMessages.TEXT_TEMPLATE, AuthMessages.HTML_TEMPLATE,
                    AuthMessages.SMS_TEMPLATE, organisation.isPhoneCanLogin());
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
