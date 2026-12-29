package com.nexxserve.nexxauth.service.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.service.notify.NexxnotifyApi.FlowMessageContent;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class AuthMessagesTest {

    private static Organisation org(String name) {
        Organisation organisation = new Organisation();
        organisation.setId(1L);
        organisation.setName(name);
        organisation.setSlug("acme");
        return organisation;
    }

    @Test
    void eachPurposeHasItsOwnSubject() {
        var subjects = Arrays.stream(AuthMessages.Kind.values())
                .map(kind -> AuthMessages.variables(org("Acme"), kind, "123456", null, Duration.ofMinutes(10))
                        .get("subject"))
                .collect(Collectors.toSet());
        // A two-step code and a passwordless code are both sign-in codes.
        assertThat(subjects).hasSize(AuthMessages.Kind.values().length - 1);
    }

    @Test
    void aCodeMessageCarriesTheCodeAndALinkMessageTheLink() {
        Map<String, Object> code = AuthMessages.variables(org("Acme"), AuthMessages.Kind.PASSWORD_RESET, "123456",
                null, Duration.ofMinutes(10));
        assertThat(code).containsEntry("code", "123456").doesNotContainKey("link")
                .containsEntry("expires_minutes", 10L);
        assertThat((String) code.get("sms")).contains("123456").contains("10 min");
        assertThat((String) code.get("message")).contains("123456").contains("new password");

        Map<String, Object> link = AuthMessages.variables(org("Acme"), AuthMessages.Kind.VERIFY_EMAIL, null,
                "https://auth.example/acme/auth/verifications/complete?token=abc", Duration.ofMinutes(60));
        assertThat(link).doesNotContainKey("code");
        assertThat((String) link.get("action_html")).contains("href=\"https://auth.example/acme/auth/verifications"
                + "/complete?token=abc\"");
        assertThat((String) link.get("sms")).contains("?token=abc");
    }

    @Test
    void theOrganisationNameIsEscapedInHtml() {
        Map<String, Object> vars = AuthMessages.variables(org("<b>Evil & Co</b>"), AuthMessages.Kind.SIGN_IN,
                "123456", null, Duration.ofMinutes(10));
        assertThat((String) vars.get("intro")).contains("&lt;b&gt;Evil &amp; Co&lt;/b&gt;").doesNotContain("<b>");
        assertThat((String) vars.get("subject")).contains("<b>Evil & Co</b>");
    }

    @Test
    void onlyTheOldDefaultTextsAreReplaced() {
        assertThat(NexxnotifyTemplates.oldEmail(new FlowMessageContent("Your Acme Ltd verification code",
                "Your Acme Ltd verification code is {{code}}.",
                "<p>Your Acme Ltd verification code is <strong>{{code}}</strong>.</p>"))).isTrue();
        assertThat(NexxnotifyTemplates.oldEmail(new FlowMessageContent("Your Acme verification code",
                "Your Acme verification code is {{code}}.",
                "<div>x</div>\n  <p>Use the verification code below to complete your sign-in or verification request:"
                        + "</p> {{code}} <p>This code will expire in 10 minutes. If you did not make this request,"
                        + " you can safely ignore this email.</p></div>"))).isTrue();
        // Edited by the organisation: kept.
        assertThat(NexxnotifyTemplates.oldEmail(new FlowMessageContent("Acme login",
                "Your Acme verification code is {{code}}.", null))).isFalse();
        assertThat(NexxnotifyTemplates.oldEmail(new FlowMessageContent("Your Acme verification code",
                "Hi! Your Acme verification code is {{code}}.", null))).isFalse();
    }
}
