package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Shift;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ShiftRepository extends JpaRepository<Shift, Long> {
    List<Shift> findByStudioIdAndOperatingDayIdOrderByRecordedAtAscIdAsc(Long studioId, Long operatingDayId);

    List<Shift> findByStudioIdAndOperatingDayIdInOrderByRecordedAtAscIdAsc(
            Long studioId, Collection<Long> operatingDayIds);

    Optional<Shift> findTopByStudioIdAndOperatingDayIdAndAccountIdOrderByRecordedAtDescIdDesc(
            Long studioId, Long operatingDayId, Long accountId);
}
