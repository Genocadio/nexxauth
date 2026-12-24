package com.nexxserve.nexxauth.repository;

import java.util.Collection;
import com.nexxserve.nexxauth.entity.OrganisationPasswordHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrganisationPasswordHistoryRepository extends JpaRepository<OrganisationPasswordHistory, Long> {

    List<OrganisationPasswordHistory> findByUserIdOrderByCreatedAtDesc(Long userId);

    void deleteByUserIdAndIdNotIn(Long userId, Collection<Long> keepIds);
}
