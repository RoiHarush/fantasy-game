package com.fantasy.domain.player;

import com.fantasy.domain.game.FixtureEntity;
import com.fantasy.domain.league.LeagueEntity;
import com.fantasy.domain.score.LeagueScoringService;
import org.hibernate.Session;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class SeasonScoreRowTest {
    @Autowired private TestEntityManager em;
    @Autowired private PlayerGameweekStatsRepository stats;
    private final LeagueScoringService scoring = new LeagueScoringService();

    @Test
    void streamMatchesEntityScoringAcrossMixedWeeksAndDoesNotRetainHistory() {
        var league = new LeagueEntity();
        var player = player(1);
        var second = player(2);
        league.setPlayerPosition(second, PlayerPosition.MIDFIELDER);
        league.setScoringRules(Map.of("CLEAN_SHEET_60.DEFENDER", 7));
        league.adjustAssists(1, 2, 1, -1);
        league.adjustPenaltiesConceded(1, 2, 0, 1);

        var aggregateOnly = week(player, 1);
        aggregateOnly.setPenaltiesConceded(1);
        aggregateOnly.setYellowCards(1);
        var doubleWeek = week(player, 2);
        doubleWeek.setAssists(1);
        doubleWeek.setGoalsConcededAtRedCard(0);
        var first = match(player, 2, 20);
        first.setAssists(1);
        first.setRedCards(1);
        first.setGoalsConceded(2);
        first.setGoalsConcededAtRedCard(0);
        var last = match(player, 2, 21);
        last.setGoalsConceded(1);
        last.setRedCards(1); // Missing fixture snapshot must not inherit the aggregate snapshot.
        last.setStarted(false);
        var other = week(second, 1);
        var single = match(second, 1, 10);
        single.setGoals(1);
        int expected = scoring.calculatePlayerGameweekPoints(aggregateOnly, List.of(), league)
                + scoring.calculatePlayerGameweekPoints(doubleWeek, List.of(first, last), league);
        int otherExpected = scoring.calculatePlayerGameweekPoints(other, List.of(single), league);
        for (int i = 3; i <= 300; i++) {
            var aggregate = week(player, i);
            var fixture = match(player, i, i + 100);
            expected += scoring.calculatePlayerGameweekPoints(aggregate, List.of(fixture), league);
        }
        em.flush();
        em.clear();
        try (var rows = stats.streamSeasonScores()) {
            assertEquals(Map.of(1, expected, 2, otherExpected), SeasonScoreRow.totals(rows, scoring, league));
        }
        // Only the two player references should remain managed after consuming the season.
        assertEquals(2, em.getEntityManager().unwrap(Session.class).getStatistics().getEntityCount());
    }

    private PlayerEntity player(int id) {
        var player = new PlayerEntity();
        player.setId(id);
        player.setPosition(PlayerPosition.DEFENDER);
        return em.persist(player);
    }

    private PlayerGameweekStatsEntity week(PlayerEntity player, int gameweek) {
        var row = new PlayerGameweekStatsEntity();
        row.setPlayer(player);
        row.setGameweek(gameweek);
        row.setMinutesPlayed(90);
        row.setStarted(true);
        return em.persist(row);
    }

    private PlayerFixtureStatsEntity match(PlayerEntity player, int gameweek, int id) {
        var fixture = new FixtureEntity();
        fixture.setId(id);
        fixture.setGameweekId(gameweek);
        var row = new PlayerFixtureStatsEntity();
        row.setPlayer(player);
        row.setFixture(em.persist(fixture));
        row.setGameweek(gameweek);
        row.setMinutesPlayed(65);
        row.setStarted(true);
        return em.persist(row);
    }
}
