package com.nexxserve.nexxauth.service.organisation;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.ClientType;
import com.nexxserve.nexxauth.exception.BadRequestException;

import java.util.EnumSet;
import java.util.Set;

/** Checks the services asked for a client against what its type may hold. */
final class ClientServices {

    private ClientServices() {
    }

    /** {@code requested}, or the type's defaults when none are asked for. */
    static Set<ClientService> forNewClient(ClientType type, Set<ClientService> requested) {
        return requested == null ? ClientService.defaultsFor(type) : checked(type, requested);
    }

    /**
     * @throws BadRequestException when {@code type} may not hold one of them
     */
    static Set<ClientService> checked(ClientType type, Set<ClientService> requested) {
        if (requested.contains(null)) {
            throw new BadRequestException("Unknown client service");
        }
        Set<ClientService> refused = EnumSet.noneOf(ClientService.class);
        refused.addAll(requested);
        refused.removeAll(ClientService.allowedFor(type));
        if (!refused.isEmpty()) {
            throw new BadRequestException(type + " clients cannot use " + refused + ": their token ships in an app "
                    + "and is public. Call these from your backend with a SERVER client.");
        }
        return requested.isEmpty() ? EnumSet.noneOf(ClientService.class) : EnumSet.copyOf(requested);
    }
}
