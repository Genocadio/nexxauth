package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.OrgUserAction;
import com.nexxserve.nexxauth.entity.OrgUserStepDismissal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrgUserStepDismissalRepository extends JpaRepository<OrgUserStepDismissal, Long> {

    List<OrgUserStepDismissal> findByOrganisationUserId(Long organisationUserId);

    Optional<OrgUserStepDismissal> findByOrganisationUserIdAndAction(Long organisationUserId, OrgUserAction action);
}
