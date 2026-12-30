package com.dawnrise.identity.user.repository;

import com.dawnrise.identity.user.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import com.dawnrise.identity.user.enums.UserRole;
import com.dawnrise.identity.user.enums.UserStatus;
import java.util.Collection;
import java.util.List;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByOrganizationIdAndUsername(
            Long organizationId,
            String username
    );

    Optional<User> findByOrganizationIdAndEmail(
            Long organizationId,
            String email
    );

    Optional<User> findByOrganizationIdAndId(
            Long organizationId,
            Long userId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select user
            from User user
            where user.organizationId = :organizationId
                and user.id = :userId
            """)
    Optional<User> findByOrganizationIdAndIdForUpdate(
            @Param("organizationId") Long organizationId,
            @Param("userId") Long userId
    );

    Optional<User> findByOrganizationIdAndEmailIgnoreCase(
            Long organizationId,
            String email
    );

    boolean existsByOrganizationIdAndEmailIgnoreCase(
            Long organizationId,
            String email
    );

    boolean existsByOrganizationIdAndUsername(
            Long organizationId,
            String username
    );

    boolean existsByOrganizationIdAndEmail(
            Long organizationId,
            String email
    );

    Page<User> findAllByOrganizationId(
            Long organizationId,
            Pageable pageable
    );

    /** People holding at least one role outside the family roles, or still waiting for a role. */
    @Query("""
            select user
            from User user
            where user.organizationId = :organizationId
                and (user.roles is empty
                    or exists (select 1 from User member join member.roles role
                        where member.id = user.id
                            and role not in (com.dawnrise.identity.user.enums.UserRole.STUDENT,
                                com.dawnrise.identity.user.enums.UserRole.PARENT)))
            """)
    Page<User> findStaffByOrganizationId(
            @Param("organizationId") Long organizationId,
            Pageable pageable
    );

    /** People who are only students or parents. */
    @Query("""
            select user
            from User user
            where user.organizationId = :organizationId
                and user.roles is not empty
                and not exists (select 1 from User member join member.roles role
                    where member.id = user.id
                        and role not in (com.dawnrise.identity.user.enums.UserRole.STUDENT,
                            com.dawnrise.identity.user.enums.UserRole.PARENT))
            """)
    Page<User> findFamiliesByOrganizationId(
            @Param("organizationId") Long organizationId,
            Pageable pageable
    );

    @Query("""
            select user
            from User user
            where user.organizationId = :organizationId
                and lower(concat(user.firstName, ' ', coalesce(user.lastName, ''), ' ', user.username))
                    like :pattern escape '!'
                and ((:staff = true and (user.roles is empty
                        or exists (select 1 from User member join member.roles role
                            where member.id = user.id
                                and role not in (com.dawnrise.identity.user.enums.UserRole.STUDENT,
                                    com.dawnrise.identity.user.enums.UserRole.PARENT))))
                    or (:families = true and user.roles is not empty
                        and not exists (select 1 from User member join member.roles role
                            where member.id = user.id
                                and role not in (com.dawnrise.identity.user.enums.UserRole.STUDENT,
                                    com.dawnrise.identity.user.enums.UserRole.PARENT))))
                and (:anyRole = true or exists (
                    select 1 from User holder join holder.roles heldRole
                    where holder = user and heldRole in :roles))
            """)
    Page<User> searchByOrganizationId(
            @Param("organizationId") Long organizationId,
            @Param("pattern") String pattern,
            @Param("staff") boolean staff,
            @Param("families") boolean families,
            @Param("anyRole") boolean anyRole,
            @Param("roles") Collection<UserRole> roles,
            Pageable pageable
    );

    @Query("""
            select count(user)
            from User user
            join user.roles role
            where user.organizationId = :organizationId
                and user.status = :status
                and role = :role
            """)
    long countByOrganizationIdAndStatusAndRole(
            @Param("organizationId") Long organizationId,
            @Param("status") UserStatus status,
            @Param("role") UserRole role
    );

    @Query("""
            select count(user)
            from User user
            join user.roles role
            where user.organizationId = :organizationId
                and role = :role
            """)
    long countByOrganizationIdAndRole(
            @Param("organizationId") Long organizationId,
            @Param("role") UserRole role
    );

    List<User> findAllByOrganizationIdAndIdIn(
            Long organizationId,
            Collection<Long> userIds
    );
}
