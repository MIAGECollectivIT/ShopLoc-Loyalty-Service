package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository;

import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.VfpParkingSessionJpaEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data JPA repository for VFP parking sessions. */
public interface SpringDataVfpParkingSessionRepository
    extends JpaRepository<VfpParkingSessionJpaEntity, Long> {

  boolean existsByUserIdAndSessionDate(String userId, LocalDate sessionDate);

  Optional<VfpParkingSessionJpaEntity> findFirstByUserIdAndSessionDateOrderByCreatedAtDesc(
      String userId, LocalDate sessionDate);

  @Query(
      "SELECT s.sessionDate, COUNT(s) FROM VfpParkingSessionJpaEntity s "
          + "WHERE s.sessionDate BETWEEN :from AND :to GROUP BY s.sessionDate ORDER BY s.sessionDate")
  List<Object[]> countDailySessionsBetween(
      @Param("from") LocalDate from, @Param("to") LocalDate to);
}
