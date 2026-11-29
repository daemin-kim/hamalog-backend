package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.AvatarItem;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AvatarItemRepository extends JpaRepository<AvatarItem, Long> {

    // 시더: code 기준 upsert
    List<AvatarItem> findByCodeIn(Collection<String> codes);

    // 판매·착용 가능한 카탈로그
    List<AvatarItem> findByActiveTrue();
}
