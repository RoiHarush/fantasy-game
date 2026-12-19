package com.fantasy.domain.score;

import com.fantasy.domain.player.PlayerGameweekStatsEntity;
import com.fantasy.domain.player.PlayerFixtureStatsEntity;
import com.fantasy.domain.player.RawGameStats;
import org.springframework.stereotype.Service;

@Service
public class PlayerStatsUpdater {

    private final LeagueScoringService leagueScoringService;

    public PlayerStatsUpdater(LeagueScoringService leagueScoringService) {
        this.leagueScoringService = leagueScoringService;
    }

    public void update(PlayerGameweekStatsEntity target, RawGameStats raw) {
        updateRedCardSnapshot(target, raw);
        target.setMinutesPlayed(raw.minutes());
        target.setGoals(raw.goals());
        target.setAssists(raw.assists());
        target.setGoalsConceded(raw.goalsConceded());
        target.setYellowCards(raw.yellowCards());
        target.setRedCards(raw.redCards());
        target.setPenaltiesSaved(raw.penaltiesSaved());
        target.setPenaltiesMissed(raw.penaltiesMissed());
        target.setOwnGoals(raw.ownGoals());
        target.setStarted(raw.started());
        target.setOpponentTeamId(raw.opponentTeamId());
        target.setWasHome(raw.wasHome());

        int goalsConcededForScoring = target.getGoalsConcededForScoring();
        boolean cleanSheet30 = goalsConcededForScoring == 0 && raw.minutes() >= 30;
        target.setCleanSheet(cleanSheet30);
        target.setCleanSheet30(cleanSheet30);
        target.setCleanSheet45(goalsConcededForScoring == 0 && raw.minutes() >= 46);
        target.setCleanSheet60(goalsConcededForScoring == 0 && raw.minutes() >= 60);
        target.setTotalPoints(leagueScoringService.calculatePlayerPoints(target, null));
    }

    public void update(PlayerFixtureStatsEntity target, RawGameStats raw) {
        updateRedCardSnapshot(target, raw);
        target.setMinutesPlayed(raw.minutes());
        target.setGoals(raw.goals());
        target.setAssists(raw.assists());
        target.setGoalsConceded(raw.goalsConceded());
        target.setYellowCards(raw.yellowCards());
        target.setRedCards(raw.redCards());
        target.setPenaltiesSaved(raw.penaltiesSaved());
        target.setPenaltiesMissed(raw.penaltiesMissed());
        target.setOwnGoals(raw.ownGoals());
        target.setStarted(raw.started());
        target.setOpponentTeamId(raw.opponentTeamId());
        target.setWasHome(raw.wasHome());
        target.setTotalPoints(leagueScoringService.calculateFixturePlayerScore(target, null).totalPoints());
    }

    private void updateRedCardSnapshot(PlayerGameweekStatsEntity target, RawGameStats raw) {
        if (raw.redCards() == 0) {
            target.setGoalsConcededAtRedCard(null);
        } else if (target.getRedCards() == 0 && target.getGoalsConcededAtRedCard() == null) {
            target.setGoalsConcededAtRedCard(raw.goalsConceded());
        }
    }

    private void updateRedCardSnapshot(PlayerFixtureStatsEntity target, RawGameStats raw) {
        if (raw.redCards() == 0) {
            target.setGoalsConcededAtRedCard(null);
        } else if (target.getRedCards() == 0 && target.getGoalsConcededAtRedCard() == null) {
            target.setGoalsConcededAtRedCard(raw.goalsConceded());
        }
    }
}
