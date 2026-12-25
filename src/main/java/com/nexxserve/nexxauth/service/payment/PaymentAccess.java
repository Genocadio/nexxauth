package com.nexxserve.nexxauth.service.payment;

import com.nexxserve.nexxauth.entity.ClientService;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.Platform;
import com.nexxserve.nexxauth.exception.ForbiddenException;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.organisation.TenantBackendAccess;
import com.nexxserve.nexxauth.service.platform.PlatformAccess;
import org.springframework.stereotype.Component;

/**
 * Who may do what with NexxPay. Payment setup is console-only: members read,
 * super users change it. Payments are created and read by the tenant's own
 * backend (a SERVER client, whose token never ships in an app) or by a super
 * user from the console; mobile and web clients and org users never can, so a
 * leaked app key cannot push payment prompts to people's phones.
 */
@Component
public class PaymentAccess {

    private final PlatformAccess platformAccess;
    private final TenantBackendAccess tenantAccess;

    public PaymentAccess(PlatformAccess platformAccess, TenantBackendAccess tenantAccess) {
        this.platformAccess = platformAccess;
        this.tenantAccess = tenantAccess;
    }

    public void requireSetupRead(Platform platform, OrgActor actor) {
        requireConsole(actor);
        platformAccess.requireMember(platform, actor);
    }

    public void requireSetupWrite(Platform platform, OrgActor actor) {
        requireConsole(actor);
        platformAccess.requireSuperUser(platform, actor);
    }

    public void requirePaymentWrite(Platform platform, Organisation organisation, OrgActor actor) {
        tenantAccess.requireWrite(platform, organisation, ClientService.PAYMENTS, actor);
    }

    public void requirePaymentRead(Platform platform, Organisation organisation, OrgActor actor) {
        tenantAccess.requireRead(platform, organisation, ClientService.PAYMENTS, actor);
    }

    /** How the payment's requester is recorded: a console email or the client's name. */
    private static void requireConsole(OrgActor actor) {
        if (actor == null || !actor.isPlatformUser()) {
            throw new ForbiddenException("Payment setup is managed from the console");
        }
    }
}
