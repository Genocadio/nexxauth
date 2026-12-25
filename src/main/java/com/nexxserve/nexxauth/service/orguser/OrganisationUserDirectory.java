package com.nexxserve.nexxauth.service.orguser;

import com.nexxserve.nexxauth.dto.response.OrganisationUserResponse;
import com.nexxserve.nexxauth.dto.response.OrganisationUserSummaryResponse;
import com.nexxserve.nexxauth.dto.response.PageResponse;
import com.nexxserve.nexxauth.entity.Organisation;
import com.nexxserve.nexxauth.entity.OrganisationUser;
import com.nexxserve.nexxauth.mapper.OrganisationUserMapper;
import com.nexxserve.nexxauth.repository.OrganisationUserRepository;
import com.nexxserve.nexxauth.security.OrgActor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** An organisation's users as a whole: the paged, searchable list and the account counts. */
@Service
public class OrganisationUserDirectory {

    private final OrgUserAccess access;
    private final OrganisationUserRepository userRepository;
    private final OrganisationUserMapper userMapper;
    private final OrganisationUserFieldService userFieldService;

    public OrganisationUserDirectory(OrgUserAccess access, OrganisationUserRepository userRepository,
                                     OrganisationUserMapper userMapper, OrganisationUserFieldService userFieldService) {
        this.access = access;
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.userFieldService = userFieldService;
    }

    /**
     * Lists tenant users, including soft-deleted ones so administrators can see
     * accounts marked for deletion and restore them before the purge.
     *
     * @param status one of {@code all}, {@code active}, {@code deactivated} or
     *               {@code deleted}; null/blank means {@code all}
     * @param search free text matched against name, username, addresses and
     *               custom field values
     */
    @Transactional(readOnly = true)
    public PageResponse<OrganisationUserResponse> list(String platformSlug, Long organisationId,
                                                       OrgActor requester, String status, String search,
                                                       int page, int size) {
        Organisation organisation = access.forRead(platformSlug, organisationId, requester);
        Page<OrganisationUser> found = userRepository.findAll(
                OrganisationUserSearch.of(organisation.getId(), status, search),
                PageResponse.request(page, size, Sort.by("createdAt", "id")));
        List<Long> ids = found.map(OrganisationUser::getId).getContent();
        Map<Long, OrganisationUser> detailed = new HashMap<>();
        userRepository.findWithDetailsByIdIn(ids).forEach(user -> detailed.put(user.getId(), user));
        Map<Long, Map<String, String>> metadata = userFieldService.readMetadataByUserIds(ids);
        return PageResponse.of(found.map(user -> userMapper.toResponse(detailed.get(user.getId()),
                metadata.getOrDefault(user.getId(), Map.of()))));
    }

    /** How many accounts the organisation has, by state and by what they still have to verify. */
    @Transactional(readOnly = true)
    public OrganisationUserSummaryResponse summary(String platformSlug, Long organisationId, OrgActor requester) {
        Long id = access.forRead(platformSlug, organisationId, requester).getId();
        Object[] states = userRepository.countByState(id).getFirst();
        return new OrganisationUserSummaryResponse(
                ((Number) states[0]).longValue(), ((Number) states[1]).longValue(), ((Number) states[2]).longValue(),
                userRepository.countWithoutAddress(id),
                userRepository.countEmailUnverified(id, false), userRepository.countEmailUnverified(id, true),
                userRepository.countPhoneUnverified(id, false), userRepository.countPhoneUnverified(id, true));
    }
}
