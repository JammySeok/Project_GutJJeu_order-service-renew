package jammy.orderrenew.domain.common.repository;

import jammy.orderrenew.domain.common.model.entity.OutboxEventEntity;
import jammy.orderrenew.domain.common.model.enums.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, Long> {

    List<OutboxEventEntity> findTop100ByStatusOrderByIdAsc(OutboxStatus status);

}
