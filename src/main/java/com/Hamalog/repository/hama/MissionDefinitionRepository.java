package com.Hamalog.repository.hama;

import com.Hamalog.domain.hama.MissionDefinition;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MissionDefinitionRepository extends JpaRepository<MissionDefinition, String> {

    // 화면 노출 미션 (정렬 순)
    List<MissionDefinition> findByActiveTrueOrderBySortOrderAsc();
}
