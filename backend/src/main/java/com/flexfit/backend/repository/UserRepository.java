package com.flexfit.backend.repository;

import com.flexfit.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    Optional<User> findByUsernameOrEmail(String username, String email);

    boolean existsByUsername(String username);

    boolean existsByEmail(String email);

    @Query("SELECT u.id, u.username, u.fullName, fp.state, fp.district " +
           "FROM User u LEFT JOIN FitnessProfile fp ON fp.user.id = u.id " +
           "WHERE u.active = true")
    List<Object[]> findActiveLeaderboardUsersGlobal();

    @Query("SELECT u.id, u.username, u.fullName, fp.state, fp.district " +
           "FROM User u JOIN FitnessProfile fp ON fp.user.id = u.id " +
           "WHERE u.active = true " +
           "AND fp.state IS NOT NULL AND LOWER(TRIM(fp.state)) = LOWER(:state)")
    List<Object[]> findActiveLeaderboardUsersByState(@Param("state") String state);

    @Query("SELECT u.id, u.username, u.fullName, fp.state, fp.district " +
           "FROM User u JOIN FitnessProfile fp ON fp.user.id = u.id " +
           "WHERE u.active = true " +
           "AND fp.district IS NOT NULL AND LOWER(TRIM(fp.district)) = LOWER(:district) " +
           "AND (:state = '' OR (fp.state IS NOT NULL AND LOWER(TRIM(fp.state)) = LOWER(:state)))")
    List<Object[]> findActiveLeaderboardUsersByDistrict(@Param("district") String district,
                                                        @Param("state") String state);
}
