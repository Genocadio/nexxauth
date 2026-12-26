package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.PlatformService;
import com.nexxserve.nexxauth.entity.PlatformServiceSetting;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformServiceSettingRepository extends JpaRepository<PlatformServiceSetting, Long> {

    List<PlatformServiceSetting> findByPlatformId(Long platformId);

    Optional<PlatformServiceSetting> findByPlatformIdAndService(Long platformId, PlatformService service);
}
