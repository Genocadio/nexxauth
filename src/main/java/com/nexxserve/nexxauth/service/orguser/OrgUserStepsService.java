package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.dto.response.OrgAuthStep;
import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.OrgUserStepDismissal;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.exception.BadRequestException;
import com.nexxserve.nexxauth.repository.OrgUserStepDismissalRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import com.nexxserve.nexxauth.service.orgauth.OrgUserActions;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An organisation user's own steps between sign-ins: the same list a sign-in
 * answers with (the access token's {@code actions} claim is only as fresh as the
 * token), and hiding a recommended one for a while.
 */
@Service
public class OrgUserStepsService {

    static final int DEFAULT_DISMISS_DAYS = 30;

    private final OrgUserAccess access;
    private final OrgUserActions actions;
    private final OrgUserStepDismissalRepository dismissals;

    public OrgUserStepsService(OrgUserAccess access, OrgUserActions actions,
                               OrgUserStepDismissalRepository dismissals) {
        this.access = access;
        this.actions = actions;
        this.dismissals = dismissals;
    }

    @Transactional(readOnly = true)
    public List<OrgAuthStep> steps(String platformSlug, Long organisationId, OrgActor requester) {
        return actions.steps(access.own(platformSlug, organisationId, requester));
    }

    /**
     * Hides {@code action} for {@code days}, if it is one of the user's steps
     * and may be dismissed (required steps may not). Returns the steps left.
     */
    @Transactional
    public List<OrgAuthStep> dismiss(String platformSlug, Long organisationId, OrgActor requester,
                                     OrgUserAction action, @Nullable Integer days) {
        OrganisationUser user = access.own(platformSlug, organisationId, requester);
        boolean dismissible = actions.steps(user).stream()
                .anyMatch(step -> step.action() == action && step.dismissible());
        if (!dismissible) {
            throw new BadRequestException(action + " is not a step you can dismiss");
        }
        Instant until = Instant.now().plus(Duration.ofDays(days == null ? DEFAULT_DISMISS_DAYS : days));
        OrgUserStepDismissal dismissal = dismissals.findByOrganisationUserIdAndAction(user.getId(), action)
                .orElseGet(() -> {
                    OrgUserStepDismissal fresh = new OrgUserStepDismissal();
                    fresh.setOrganisationUser(user);
                    fresh.setAction(action);
                    return fresh;
                });
        dismissal.setDismissedUntil(until);
        dismissals.save(dismissal);
        return actions.steps(user);
    }
}
