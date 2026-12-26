package com.nexxserve.nexxauth.repository;

import com.nexxserve.nexxauth.entity.NotifyChannel;
import com.nexxserve.nexxauth.entity.PlatformNotifyChannel;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlatformNotifyChannelRepository extends JpaRepository<PlatformNotifyChannel, Long> {

    List<PlatformNotifyChannel> findByPlatformId(Long platformId);

    Optional<PlatformNotifyChannel> findByPlatformIdAndChannel(Long platformId, NotifyChannel channel);
}
