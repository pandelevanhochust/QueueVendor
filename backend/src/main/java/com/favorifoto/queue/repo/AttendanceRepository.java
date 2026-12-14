package com.favorifoto.queue.repo;

import com.favorifoto.queue.entity.Attendance;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttendanceRepository extends JpaRepository<Attendance, Long> {
    List<Attendance> findTop1000ByOrderByIdDesc();
}
