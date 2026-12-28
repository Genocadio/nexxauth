package com.nexxserve.nexxauth.service.webhook;

import com.nexxserve.nexxauth.dto.response.WebhookEventsResponse.Event;
import com.nexxserve.nexxauth.entity.WebhookEventGroup;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookEventCatalogTest {

    @Test
    void everyEventIsListedOnceInTheGroupItsNameSays() {
        assertThat(WebhookEventCatalog.events()).extracting(Event::event).doesNotHaveDuplicates();
        for (Event event : WebhookEventCatalog.events()) {
            assertThat(event.group()).as(event.event()).isEqualTo(WebhookEventGroup.of(event.event()));
            assertThat(event.data()).as(event.event()).isNotEmpty();
        }
    }

    @Test
    void everyGroupHasEvents() {
        for (WebhookEventGroup group : WebhookEventGroup.values()) {
            assertThat(WebhookEventCatalog.events()).anyMatch(event -> event.group() == group);
        }
    }
}
