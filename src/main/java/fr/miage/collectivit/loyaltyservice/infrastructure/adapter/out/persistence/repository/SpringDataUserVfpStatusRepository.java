package fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.repository;

import fr.miage.collectivit.loyaltyservice.infrastructure.adapter.out.persistence.entity.UserVfpStatusJpaEntity;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Spring Data JPA repository for UserVfpStatusJpaEntity (SLE-45 / SLE-199). */
@Repository
public interface SpringDataUserVfpStatusRepository
    extends JpaRepository<UserVfpStatusJpaEntity, String> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT u FROM UserVfpStatusJpaEntity u WHERE u.userId = :userId")
  Optional<UserVfpStatusJpaEntity> findByUserIdForUpdate(@Param("userId") String userId);

  Page<UserVfpStatusJpaEntity> findByIsVfpTrue(Pageable pageable);

  List<UserVfpStatusJpaEntity> findByIsVfpTrueOrderByUserIdAsc(Pageable pageable);

  List<UserVfpStatusJpaEntity> findByIsVfpTrueAndUserIdGreaterThanOrderByUserIdAsc(
      String userId, Pageable pageable);

  @Query("SELECT u.userId FROM UserVfpStatusJpaEntity u WHERE u.isVfp = true")
  List<String> findActiveVfpUserIds();
}
