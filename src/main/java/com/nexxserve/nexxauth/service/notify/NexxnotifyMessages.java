package com.nexxserve.nexxauth.service.notify;

import com.nexxserve.nexxauth.entity.NotificationFailureCode;
import com.nexxserve.nexxauth.entity.NotificationStatus;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.VerificationChannel;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateChannelRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.CreateFlowRequest;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.InputContract;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.SendResponse;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.SendResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What nexxauth says to nexxnotify and how it reads the answers: the bodies of
 * an organisation's flow and of a send, and the reports in a send's results.
 * No I/O here; {@link NexxnotifyClient} does the calls.
 */
final class NexxnotifyMessages {

    private NexxnotifyMessages() {
    }

    /** The organisation's auth flow: email always, SMS when {@code includeSms}. */
    static CreateFlowRequest authFlow(Organisation organisation, String flowId, boolean includeSms) {
        String orgName = NexxnotifyClient.displayName(organisation);
        String text = codeText(orgName);
        List<CreateChannelRequest> channels = new ArrayList<>();
        channels.add(CreateChannelRequest.withContent("email", Map.of(
                "subject", "Your " + orgName + " verification code",
                "body", text,
                "html", "<p>Your " + orgName + " verification code is <strong>{{code}}</strong>.</p>")));
        if (includeSms) {
            channels.add(smsChannel(organisation));
        }
        return new CreateFlowRequest(flowId, orgName + " Auth", true,
                new InputContract(false, true, Map.of(
                        "code", Map.of("type", "string", "required", false),
                        "link", Map.of("type", "string", "required", false))),
                channels);
    }

    /** The console's own flow: an emailed code for a console account (verification or password reset). */
    static CreateFlowRequest consoleFlow(String flowId) {
        String text = "Your NexxAuth console code is {{code}}. It expires in 10 minutes. "
                + "If you did not ask for it, ignore this email.";
        return new CreateFlowRequest(flowId, "NexxAuth console", true,
                new InputContract(false, true, Map.of("code", Map.of("type", "string", "required", true))),
                List.of(CreateChannelRequest.withContent("email", Map.of(
                        "subject", "Your NexxAuth console code",
                        "body", text,
                        "html", "<p>Your NexxAuth console code is <strong>{{code}}</strong>.</p>"
                                + "<p>It expires in 10 minutes. If you did not ask for it, ignore this email.</p>"))));
    }

    /** Notices to console accounts (an endpoint turned off, ...): a title and a message. */
    static CreateFlowRequest consoleNoticeFlow(String flowId) {
        return new CreateFlowRequest(flowId, "NexxAuth console notices", true,
                new InputContract(false, true, Map.of(
                        "title", Map.of("type", "string", "required", true),
                        "message", Map.of("type", "string", "required", true))),
                List.of(CreateChannelRequest.withContent("email", Map.of(
                        "subject", "NexxAuth: {{title}}",
                        "body", "{{message}}\n\nYou get this because you are a super user of this platform "
                                + "in the NexxAuth console.",
                        "html", "<p>{{message}}</p><p style=\"color:#666\">You get this because you are a super "
                                + "user of this platform in the NexxAuth console.</p>"))));
    }

    static CreateChannelRequest smsChannel(Organisation organisation) {
        return CreateChannelRequest.withContent("sms",
                Map.of("body", codeText(NexxnotifyClient.displayName(organisation))));
    }

    static List<Map<String, Object>> receiverFor(VerificationChannel channel, String identifier) {
        return switch (channel) {
            case EMAIL -> List.of(Map.of("email", identifier));
            case SMS -> List.of(Map.of("phone", identifier));
        };
    }

    /**
     * How far a send got, from nexxnotify's answer. Exactly one receiver on one
     * channel is sent, so it counts once any result is on its way
     * ({@code queued}, {@code sent}) or {@code delivered}. A failed result, or
     * none at all (no channel matched), means nothing reached the person.
     *
     * @throws NotificationSendException when nothing went out
     */
    static SendReceipt receiptOf(SendResponse response) {
        List<DeliveryReport> reports = reportsIn(response);
        if (reports.stream().anyMatch(r -> r.status() == NotificationStatus.DELIVERED)) {
            return new SendReceipt(response.id(), NotificationStatus.DELIVERED);
        }
        if (reports.stream().anyMatch(r -> r.status() == NotificationStatus.SENT)) {
            return new SendReceipt(response.id(), NotificationStatus.SENT);
        }
        NotificationFailureCode code = reports.stream().map(DeliveryReport::failureCode).findFirst()
                .orElse(NotificationFailureCode.NOT_DELIVERED);
        throw new NotificationSendException(code, "The verification could not be delivered. Try a different channel");
    }

    /**
     * The report on {@code channel} in a send's latest state: still
     * {@code SENT} when nothing final, or nothing nexxauth understands, is there.
     */
    static DeliveryReport reportFor(SendResponse response, VerificationChannel channel) {
        String wanted = channel.name().toLowerCase();
        return results(response).stream()
                .filter(result -> result.channel() == null || wanted.equals(result.channel()))
                .findFirst()
                .flatMap(result -> DeliveryReport.fromNexxnotify(result.status(), result.error_code()))
                .orElse(new DeliveryReport(NotificationStatus.SENT, null));
    }

    private static List<DeliveryReport> reportsIn(SendResponse response) {
        return results(response).stream()
                .map(result -> DeliveryReport.fromNexxnotify(result.status(), result.error_code()))
                .flatMap(Optional::stream)
                .toList();
    }

    private static List<SendResult> results(SendResponse response) {
        return response.results() == null ? List.of() : response.results();
    }

    private static String codeText(String orgName) {
        return "Your " + orgName + " verification code is {{code}}.";
    }
}
