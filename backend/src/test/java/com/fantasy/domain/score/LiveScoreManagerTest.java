package com.fantasy.domain.score;

import com.fantasy.domain.game.FixtureEntity;
import com.fantasy.domain.game.FixtureRepository;
import com.fantasy.domain.player.PlayerRepository;
import com.fantasy.domain.player.PlayerGameweekStatsRepository;
import com.fantasy.domain.player.PlayerPointsRepository;
import com.fantasy.domain.player.PlayerFixtureStatsRepository;
import com.fantasy.domain.player.LeaguePlayerPointsCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.MediaType;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.junit.jupiter.api.Assertions.assertThrows;
import com.fantasy.domain.player.PlayerEntity;
import com.fantasy.domain.player.PlayerFixtureStatsEntity;
import com.fantasy.domain.player.PlayerPosition;
import com.fantasy.domain.player.RawGameStats;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveScoreManagerTest {

    @Test
    void readsLiveScoresFromResponseStreamAndRejectsMissingElementsBeforeSaving() {
        var client = new RestTemplate();
        var server = MockRestServiceServer.bindTo(client).build();
        String url = "https://fantasy.premierleague.com/api/event/11/live/";
        server.expect(requestTo(url)).andRespond(withSuccess("""
                {"elements":[{"id":1,"stats":{"minutes":88,"goals_scored":0,"assists":0,
                  "goals_conceded":0,"yellow_cards":0,"red_cards":1,"penalties_saved":0,
                  "penalties_missed":0,"own_goals":0,"starts":1},"explain":[{"fixture":12}]}]}
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(url)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        var players = mock(PlayerRepository.class);
        var player = new PlayerEntity();
        player.setId(1);
        player.setTeamId(3);
        player.setPosition(PlayerPosition.DEFENDER);
        when(players.findAll()).thenReturn(List.of(player));
        when(players.getReferenceById(1)).thenReturn(player);
        var fixtures = mock(FixtureRepository.class);
        var fixture = new FixtureEntity();
        fixture.setId(12);
        fixture.setHomeTeamId(3);
        fixture.setAwayTeamId(4);
        when(fixtures.findByGameweekId(11)).thenReturn(List.of(fixture));
        var stats = mock(PlayerGameweekStatsRepository.class);
        var matches = mock(PlayerFixtureStatsRepository.class);
        var points = mock(PlayerPointsRepository.class);
        var manager = new LiveScoreManager(stats, matches, points, players,
                new PlayerStatsUpdater(new LeagueScoringService()), client, new ObjectMapper(), fixtures,
                mock(LeaguePlayerPointsCache.class));
        manager.updateLiveScores(11);
        verify(stats).saveAll(argThat(rows -> rows.iterator().next().getTotalPoints() == 1));
        verify(matches).saveAll(argThat(rows -> rows.iterator().next().getOpponentTeamId() == 4));
        clearInvocations(stats, matches, points);
        assertThrows(IllegalStateException.class, () -> manager.updateLiveScores(11));
        verifyNoInteractions(stats, matches, points);
        server.verify();
    }

    @Test
    void singleFixtureUsesCompleteAggregateStatsMissingFromFplExplanation() {
        FixtureEntity fixture = new FixtureEntity();
        fixture.setHomeTeamId(16);
        fixture.setAwayTeamId(5);

        RawGameStats aggregate = new RawGameStats(
                79,
                0,
                0,
                2,
                0,
                0,
                0,
                0,
                0,
                true,
                0,
                false
        );

        RawGameStats fixtureStats = LiveScoreManager.withFixtureContext(aggregate, 16, fixture);

        assertEquals(79, fixtureStats.minutes());
        assertEquals(2, fixtureStats.goalsConceded());
        assertEquals(5, fixtureStats.opponentTeamId());
        assertTrue(fixtureStats.wasHome());
        assertTrue(fixtureStats.started());

        PlayerEntity player = new PlayerEntity();
        player.setId(428);
        player.setPosition(PlayerPosition.FORWARD);
        PlayerFixtureStatsEntity persistedStats = new PlayerFixtureStatsEntity();
        persistedStats.setPlayer(player);
        persistedStats.setFixture(fixture);

        LeagueScoringService scoringService = new LeagueScoringService();
        new PlayerStatsUpdater(scoringService).update(persistedStats, fixtureStats);

        assertFalse(scoringService.calculateFixturePlayerScore(persistedStats, null).lines().stream()
                .anyMatch(line -> line.label().equals("Clean sheets")));
    }

    @Test
    void singleFixturePreservesSubstituteAppearanceInsteadOfTreatingItAsAStart() {
        FixtureEntity fixture = new FixtureEntity();
        fixture.setHomeTeamId(16);
        fixture.setAwayTeamId(5);

        RawGameStats aggregate = new RawGameStats(
                20,
                0,
                0,
                1,
                0,
                0,
                0,
                0,
                0,
                false,
                0,
                false
        );
        RawGameStats fixtureStats = LiveScoreManager.withFixtureContext(aggregate, 16, fixture);

        PlayerEntity player = new PlayerEntity();
        player.setId(429);
        player.setPosition(PlayerPosition.MIDFIELDER);
        PlayerFixtureStatsEntity persistedStats = new PlayerFixtureStatsEntity();
        persistedStats.setPlayer(player);
        persistedStats.setFixture(fixture);

        LeagueScoringService scoringService = new LeagueScoringService();
        new PlayerStatsUpdater(scoringService).update(persistedStats, fixtureStats);
        PlayerScoreBreakdown score = scoringService.calculateFixturePlayerScore(persistedStats, null);

        assertFalse(persistedStats.isStarted());
        assertEquals(1, score.totalPoints());
        assertTrue(score.lines().stream().anyMatch(line ->
                line.label().equals("Minutes played") && line.points() == 1));
    }

    @Test
    void singleFixturePreservesStartingAppearanceWorthTwoPoints() {
        FixtureEntity fixture = new FixtureEntity();
        fixture.setHomeTeamId(16);
        fixture.setAwayTeamId(5);

        RawGameStats aggregate = new RawGameStats(
                79,
                0,
                0,
                2,
                0,
                0,
                0,
                0,
                0,
                true,
                0,
                false
        );
        RawGameStats fixtureStats = LiveScoreManager.withFixtureContext(aggregate, 16, fixture);

        PlayerEntity player = new PlayerEntity();
        player.setId(430);
        player.setPosition(PlayerPosition.FORWARD);
        PlayerFixtureStatsEntity persistedStats = new PlayerFixtureStatsEntity();
        persistedStats.setPlayer(player);
        persistedStats.setFixture(fixture);

        LeagueScoringService scoringService = new LeagueScoringService();
        new PlayerStatsUpdater(scoringService).update(persistedStats, fixtureStats);
        PlayerScoreBreakdown score = scoringService.calculateFixturePlayerScore(persistedStats, null);

        assertTrue(persistedStats.isStarted());
        assertEquals(2, score.totalPoints());
        assertTrue(score.lines().stream().anyMatch(line ->
                line.label().equals("Minutes played") && line.points() == 2));
    }
}
