package com.fantasy.domain.player;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public interface PlayerGameweekStatsRepository extends JpaRepository<PlayerGameweekStatsEntity, Long> {
    // Scalar projections keep a season of stats out of the JPA persistence context.
    // Preserve aggregate-only weeks and keep each double gameweek contiguous.
    @QueryHints(@QueryHint(name = HibernateHints.HINT_FETCH_SIZE, value = "256"))
    @Query("""
            select new com.fantasy.domain.player.SeasonScoreRow(
                s.id, s.player, s.gameweek, s.assists, s.penaltiesConceded, f.id,
                coalesce(f.minutesPlayed, s.minutesPlayed), coalesce(f.goals, s.goals),
                coalesce(f.assists, s.assists), coalesce(f.goalsConceded, s.goalsConceded),
                case when f.id is null then s.goalsConcededAtRedCard else f.goalsConcededAtRedCard end,
                coalesce(f.yellowCards, s.yellowCards), coalesce(f.redCards, s.redCards),
                coalesce(f.penaltiesSaved, s.penaltiesSaved), coalesce(f.penaltiesMissed, s.penaltiesMissed),
                coalesce(f.ownGoals, s.ownGoals), coalesce(f.started, s.started))
            from PlayerGameweekStatsEntity s
            left join PlayerFixtureStatsEntity f on f.player = s.player and f.gameweek = s.gameweek
            order by s.id, f.id
            """)
    Stream<SeasonScoreRow> streamSeasonScores();

    List<PlayerGameweekStatsEntity> findByPlayer_Id(int playerId);
    Optional<PlayerGameweekStatsEntity> findByPlayer_IdAndGameweek(int playerId, int gameweek);
    List<PlayerGameweekStatsEntity> findByGameweek(int gameweek);
    @Query("SELECT new com.fantasy.domain.player.PlayerAssistedDto(s.player.id, s.player.viewName, s.assists, s.player.teamId) " +
            "FROM PlayerGameweekStatsEntity s " +
            "WHERE s.gameweek = :gwId AND s.assists > 0")
    List<PlayerAssistedDto> findPlayersWithAssists(@Param("gwId") int gwId);

    @Query("SELECT new com.fantasy.domain.player.PlayerPenaltyDto(s.player.id, s.player.viewName, s.penaltiesConceded, s.player.teamId) " +
            "FROM PlayerGameweekStatsEntity s " +
            "WHERE s.gameweek = :gameweek AND s.penaltiesConceded > 0")
    List<PlayerPenaltyDto> findPlayersWithPenalties(@Param("gameweek") int gameweek);
}
