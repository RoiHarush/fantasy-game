package com.fantasy.domain.league;

import com.fantasy.domain.game.GameWeekRepository;
import com.fantasy.domain.player.LeagueCrownService;
import com.fantasy.domain.player.LeaguePlayerPointsCache;
import com.fantasy.domain.player.PlayerFixtureStatsRepository;
import com.fantasy.domain.player.PlayerGameweekStatsRepository;
import com.fantasy.domain.score.LeagueScoringService;
import com.fantasy.domain.team.UserPointsRepository;
import com.fantasy.domain.team.UserPointsEntity;
import com.fantasy.domain.team.UserSquadEntity;
import com.fantasy.domain.team.UserSquadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

@Service
public class PlayerPointsCorrectionService {
    private static final Logger log = LoggerFactory.getLogger(PlayerPointsCorrectionService.class);
    private final LeagueRepository leagues;
    private final GameWeekRepository weeks;
    private final PlayerGameweekStatsRepository stats;
    private final PlayerFixtureStatsRepository fixtures;
    private final UserSquadRepository squads;
    private final UserPointsRepository points;
    private final LeagueScoringService scoring;
    private final LeagueCrownService crowns;
    private final LeaguePlayerPointsCache cache;

    public PlayerPointsCorrectionService(LeagueRepository leagues, GameWeekRepository weeks,
            PlayerGameweekStatsRepository stats, PlayerFixtureStatsRepository fixtures,
            UserSquadRepository squads, UserPointsRepository points, LeagueScoringService scoring,
            LeagueCrownService crowns, LeaguePlayerPointsCache cache) {
        this.leagues = leagues;
        this.weeks = weeks;
        this.stats = stats;
        this.fixtures = fixtures;
        this.squads = squads;
        this.points = points;
        this.scoring = scoring;
        this.crowns = crowns;
        this.cache = cache;
    }

    public record Manager(int userId, String name, String role, int multiplier, int weekPoints, int totalPoints) {}
    public record Preview(long leagueId, int gameweek, int playerId, String playerName,
                          int basePoints, int currentPoints, Manager manager) {}
    public record Change(String targetPoints, Preview expected) {}
    private record Snapshot(Preview preview, UserPointsEntity score) {}

    @Transactional(readOnly = true)
    public Preview preview(long leagueId, int gameweek, int playerId) {
        var league = leagues.findById(leagueId)
                .orElseThrow(() -> new IllegalArgumentException("League not found."));
        return inspect(league, gameweek, playerId).preview();
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Preview apply(long leagueId, int gameweek, int playerId, Change change, int actorId) {
        if (change == null || change.expected() == null || change.targetPoints() == null
                || !change.targetPoints().matches("-?[0-9]{1,3}")) {
            throw new IllegalArgumentException("Preview the change and enter whole points from -999 to 999.");
        }
        var league = leagues.findByIdWithLock(leagueId)
                .orElseThrow(() -> new IllegalArgumentException("League not found."));
        Snapshot snapshot = inspect(league, gameweek, playerId);
        Preview before = snapshot.preview();
        if (!before.equals(change.expected())) {
            throw new IllegalStateException("The score or squad changed. Refresh the preview and try again.");
        }
        int target = Integer.parseInt(change.targetPoints());
        if (target == before.currentPoints()) return before;
        league.setPointsAdjustment(playerId, gameweek, Math.subtractExact(target, before.basePoints()));
        Manager manager = before.manager();
        if (manager != null && manager.multiplier() > 0) {
            // Adjust just this contribution. A full rescore could undo manual manager corrections.
            int delta = Math.multiplyExact(Math.subtractExact(target, before.currentPoints()), manager.multiplier());
            var score = snapshot.score();
            score.setPoints(Math.addExact(score.getPoints(), delta));
            score.getUser().setTotalPoints(Math.addExact(score.getUser().getTotalPoints(), delta));
            crowns.reconcileLeagueGameweek(league, gameweek);
        }
        Preview after = inspect(league, gameweek, playerId).preview();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                cache.invalidateLeague(leagueId);
                log.info("Player score corrected: admin={}, league={}, gw={}, player={}, before={}, after={}, manager={}",
                        actorId, leagueId, gameweek, playerId, before.currentPoints(), target,
                        manager == null ? null : manager.userId());
            }
        });
        return after;
    }

    private Snapshot inspect(LeagueEntity league, int gameweek, int playerId) {
        var week = weeks.findById(gameweek)
                .orElseThrow(() -> new IllegalArgumentException("Gameweek not found."));
        if (!week.isCalculated()) throw new IllegalStateException("This gameweek has not been finalized.");
        var row = stats.findByPlayer_IdAndGameweek(playerId, gameweek)
                .orElseThrow(() -> new IllegalArgumentException("No stats for this player in this gameweek."));
        int current = scoring.calculatePlayerGameweekPoints(row,
                fixtures.findByPlayer_IdAndGameweekOrderByFixture_KickoffTime(playerId, gameweek), league);
        var owners = squads.findByLeagueIdAndGameweek(league.getId(), gameweek).stream()
                .filter(s -> s.getStartingLineup().contains(playerId) || s.getBenchMap().containsValue(playerId)
                        || Objects.equals(s.getIrId(), playerId))
                .toList();
        if (owners.size() > 1) throw new IllegalStateException("Conflicting historical owners. Check the saved squads.");
        UserPointsEntity score = owners.isEmpty() ? null
                : points.findByUser_IdAndGameweek(owners.getFirst().getUser().getId(), gameweek)
                        .orElseThrow(() -> new IllegalStateException("Missing historical manager points."));
        Preview preview = new Preview(league.getId(), gameweek, playerId, row.getPlayer().getViewName(),
                current - league.pointsAdjustment(playerId, gameweek), current,
                score == null ? null : manager(owners.getFirst(), playerId, score));
        return new Snapshot(preview, score);
    }

    private Manager manager(UserSquadEntity squad, int playerId, UserPointsEntity score) {
        var data = squad.getUser();
        boolean starter = squad.getStartingLineup().contains(playerId);
        boolean captain = starter && Objects.equals(squad.getCaptainId(), playerId);
        boolean bench = squad.getBenchMap().containsValue(playerId);
        boolean boost = bench && squad.isBenchBoostActive();
        int multiplier = captain ? (squad.isTripleCaptainActive() ? 3 : 2) : (starter || boost ? 1 : 0);
        String role = captain ? (multiplier == 3 ? "Triple captain" : "Captain")
                : starter ? "Starter" : boost ? "Bench boost" : bench ? "Bench" : "IR";
        return new Manager(data.getUser().getId(), data.getUser().getFullName(), role, multiplier,
                score.getPoints(), data.getTotalPoints());
    }
}
