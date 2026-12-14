package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence;

import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.VfpTransitTicketJpaEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data repository for VfpTransitTicketJpaEntity. */
@Repository
public interface SpringDataVfpTransitTicketRepository
    extends JpaRepository<VfpTransitTicketJpaEntity, Long> {

  boolean existsByUserIdAndTicketDate(String userId, LocalDate ticketDate);

  Optional<VfpTransitTicketJpaEntity> findFirstByUserIdAndTicketDateOrderByStartedAtDesc(
      String userId, LocalDate ticketDate);

  @Query(
      "SELECT t.ticketDate, COUNT(t) FROM VfpTransitTicketJpaEntity t "
          + "WHERE t.ticketDate BETWEEN :from AND :to GROUP BY t.ticketDate ORDER BY t.ticketDate")
  List<Object[]> countDailyTicketsBetween(
      @Param("from") LocalDate from, @Param("to") LocalDate to);
}
