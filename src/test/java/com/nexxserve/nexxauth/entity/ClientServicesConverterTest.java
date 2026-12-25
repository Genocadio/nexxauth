package com.nexxserve.nexxauth.entity;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ClientServicesConverterTest {

    private final ClientServicesConverter converter = new ClientServicesConverter();

    @Test
    void storesInDeclarationOrderAndReadsBack() {
        String stored = converter.convertToDatabaseColumn(Set.of(ClientService.WEBHOOKS, ClientService.USERS));
        assertThat(stored).isEqualTo("USERS,WEBHOOKS");
        assertThat(converter.convertToEntityAttribute(stored))
                .containsExactlyInAnyOrder(ClientService.USERS, ClientService.WEBHOOKS);
    }

    @Test
    void emptyAndUnknownNamesGrantNothing() {
        assertThat(converter.convertToDatabaseColumn(EnumSet.noneOf(ClientService.class))).isEmpty();
        assertThat(converter.convertToEntityAttribute("")).isEmpty();
        assertThat(converter.convertToEntityAttribute("ADMIN, USERS")).containsExactly(ClientService.USERS);
    }

    @Test
    void aClientTypeNeverHoldsMoreThanItMay() {
        Set<ClientService> all = EnumSet.allOf(ClientService.class);
        assertThat(ClientService.effective(ClientType.IOS, all)).isEmpty();
        assertThat(ClientService.effective(ClientType.SERVER, all)).isEqualTo(all);
        assertThat(ClientService.defaultsFor(ClientType.SERVER)).doesNotContain(ClientService.PAYMENTS);
    }
}
