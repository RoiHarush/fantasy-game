package com.fantasy.domain.league;

import com.fantasy.domain.game.GameWeekEntity;
import com.fantasy.domain.league.PlayerPointsCorrectionService.Change;
import com.fantasy.domain.player.*;
import com.fantasy.domain.score.LeagueScoringService;
import com.fantasy.domain.team.*;
import com.fantasy.domain.user.UserEntity;
import com.fantasy.domain.user.UserRole;
import com.fantasy.domain.user.admin.SuperAdminPlayerPointsController;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DataJpaTest(showSql = false, properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({PlayerPointsCorrectionService.class, LeagueScoringService.class, LeagueCrownService.class,
        LeaguePlayerPointsCache.class, SuperAdminPlayerPointsController.class, PlayerPointsCorrectionTest.Security.class})
class PlayerPointsCorrectionTest {
    @EnableMethodSecurity
    static class Security {}

    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired PlayerPointsCorrectionService service;
    @Autowired SuperAdminPlayerPointsController controller;
    @Autowired LeaguePlayerPointsCache cache;

    @Test
    void correctionCountsOnceInDoubleWeeksAndSurvivesStatChanges() {
        var league = new LeagueEntity();
        var player = new PlayerEntity();
        player.setId(7);
        player.setPosition(PlayerPosition.DEFENDER);
        var week = new PlayerGameweekStatsEntity();
        week.setGameweek(11);
        week.setPlayer(player);
        var first = new PlayerFixtureStatsEntity();
        first.setPlayer(player);
        first.setGameweek(11);
        first.setStarted(true);
        first.setMinutesPlayed(90);
        var second = new PlayerFixtureStatsEntity();
        second.setPlayer(player);
        second.setGameweek(11);
        var scoring = new LeagueScoringService();
        league.setPointsAdjustment(7, 11, -2);
        var matches = List.of(first, second);
        assertEquals(4, scoring.calculatePlayerGameweekPoints(week, matches, league));
        assertEquals(6, scoring.calculateFixturePlayerScore(first, league).totalPoints());
        assertEquals(6, scoring.calculatePlayerGameweekPoints(week, matches, null));
        second.setGoals(1);
        var score = scoring.calculatePlayerGameweekScore(week, matches, league);
        assertEquals(10, score.totalPoints());
        assertEquals(1, score.lines().stream().filter(line -> line.label().equals("Points adjustment")).count());
    }

    @Test
    void ordinaryUsersCannotInspectOrWrite() {
        var auth = new UsernamePasswordAuthenticationToken(1, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        SecurityContextHolder.getContext().setAuthentication(auth);
        try {
            assertThrows(AccessDeniedException.class, () -> controller.preview(1, 1, 1));
            assertThrows(AccessDeniedException.class, () -> controller.apply(1, 1, 1, null, auth));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void commitsOnlyTheHistoricalContributionAndCanRestoreIt() throws Exception {
        var league = tx.execute(status -> seed());
        long id = league.getId();
        var initial = service.preview(id, 11, 1);
        assertEquals(-3, initial.currentPoints());
        assertEquals(2, initial.manager().multiplier());
        cache.getOrLoad(id, () -> Map.of(1, -3));
        var change = new Change("1", initial);
        submitAsSuperAdmin(id);
        var saved = service.preview(id, 11, 1);
        assertEquals(1, saved.currentPoints());
        assertEquals(48, saved.manager().weekPoints());
        assertEquals(108, saved.manager().totalPoints());
        assertEquals(Map.of(1, 1), cache.getOrLoad(id, () -> Map.of(1, 1)));
        assertThrows(IllegalStateException.class, () -> service.apply(id, 11, 1, change, 99));
        assertThrows(IllegalArgumentException.class, () -> service.apply(id, 11, 1, new Change("1.5", saved), 99));
        assertThrows(IllegalStateException.class, () -> service.preview(id, 12, 1));
        assertThrows(IllegalArgumentException.class, () -> service.preview(id, 11, 999));
        tx.executeWithoutResult(status -> {
            var squad = em.createQuery("select s from UserSquadEntity s where s.gameweek=11", UserSquadEntity.class)
                    .getSingleResult();
            assertEquals(1, squad.getCrownPlayerId());
            assertEquals(2, squad.getCrownPoints());
            var other = em.createQuery("select l from LeagueEntity l where l.id <> :id", LeagueEntity.class)
                    .setParameter("id", id).getSingleResult();
            assertEquals(0, other.pointsAdjustment(1, 11));
            assertEquals(0, em.find(LeagueEntity.class, id).pointsAdjustment(1, 12));
        });
        assertEquals(initial, service.apply(id, 11, 1, new Change("-3", saved), 99));
        var bench = service.preview(id, 11, 2);
        assertEquals(0, bench.manager().multiplier());
        assertEquals(100, service.apply(id, 11, 2, new Change("-4", bench), 99).manager().totalPoints());
        var free = service.preview(id, 11, 3);
        assertNull(free.manager());
        assertEquals(7, service.apply(id, 11, 3, new Change("7", free), 99).currentPoints());
        tx.executeWithoutResult(status -> {
            var squad = em.createQuery("select s from UserSquadEntity s where s.gameweek=11", UserSquadEntity.class)
                    .getSingleResult();
            assertNull(squad.getCrownPlayerId());
            squad.setTripleCaptainActive(true);
            squad.setBenchBoostActive(true);
            squad.setIrId(3);
        });
        assertEquals(3, service.preview(id, 11, 1).manager().multiplier());
        var boost = service.preview(id, 11, 2);
        assertEquals(1, boost.manager().multiplier());
        assertEquals(99, service.apply(id, 11, 2, new Change("-5", boost), 99).manager().totalPoints());
        var ir = service.preview(id, 11, 3);
        assertEquals("IR", ir.manager().role());
        assertEquals(99, service.apply(id, 11, 3, new Change("8", ir), 99).manager().totalPoints());
    }

    private void submitAsSuperAdmin(long leagueId) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        var admin = new UsernamePasswordAuthenticationToken("99", null,
                List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));
        SecurityContextHolder.getContext().setAuthentication(admin);
        try {
            String path = "/api/admin/leagues/" + leagueId + "/players/1/points/11";
            String preview = mvc.perform(get(path).principal(admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currentPoints").value(-3))
                    .andReturn().getResponse().getContentAsString();
            mvc.perform(put(path).principal(admin).contentType("application/json")
                            .content("{\"targetPoints\":\"1\",\"expected\":" + preview + "}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currentPoints").value(1))
                    .andExpect(jsonPath("$.manager.weekPoints").value(48))
                    .andExpect(jsonPath("$.manager.totalPoints").value(108));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private LeagueEntity seed() {
        var user = new UserEntity();
        user.setName("Manager");
        user.setUsername("manager");
        user.setEmail("test@example.com");
        user.setRole(UserRole.ROLE_USER);
        user.setRegisteredAt(LocalDateTime.now());
        user.setPassword("test");
        em.persist(user);
        var league = new LeagueEntity("Test", "TEST", user, List.of(user));
        em.persist(league);
        em.persist(new LeagueEntity("Other", "OTHER", user, List.of()));
        var data = new UserGameDataEntity();
        data.setUser(user);
        data.setLeague(league);
        data.setTotalPoints(100);
        em.persist(data);
        var squad = new UserSquadEntity();
        squad.setGameweek(11);
        squad.setUser(data);
        squad.setStartingLineup(List.of(1));
        squad.setCaptainId(1);
        squad.setBenchMap(Map.of("S1", 2));
        em.persist(squad);
        var points = new UserPointsEntity();
        points.setUser(data);
        points.setGameweek(11);
        points.setPoints(40);
        em.persist(points);
        var week = new GameWeekEntity(11, "GW11", null, null, "FINISHED");
        week.setCalculated(true);
        em.persist(week);
        em.persist(new GameWeekEntity(12, "GW12", null, null, "LIVE"));
        for (int i = 1; i <= 3; i++) {
            var player = new PlayerEntity();
            player.setId(i);
            player.setPosition(PlayerPosition.DEFENDER);
            player.setViewName("Player " + i);
            em.persist(player);
            var stats = new PlayerGameweekStatsEntity();
            stats.setGameweek(11);
            stats.setPlayer(player);
            stats.setStarted(true);
            stats.setMinutesPlayed(88);
            stats.setRedCards(1);
            stats.setGoalsConceded(2);
            em.persist(stats);
        }
        return league;
    }
}
