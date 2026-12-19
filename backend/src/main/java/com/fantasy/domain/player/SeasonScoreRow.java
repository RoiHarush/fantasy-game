package com.fantasy.domain.player;

import com.fantasy.domain.score.LeagueScoringService;
import com.fantasy.domain.league.LeagueEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** One fixture, or the weekly stats when the player has no fixture rows. */
public record SeasonScoreRow(
        Long weekRowId, PlayerEntity player, int gameweek, int weeklyAssists, int weeklyPenalties,
        Long fixtureRowId, int minutes, int goals, int assists, int conceded, Integer concededAtRed,
        int yellowCards, int redCards, int saved, int missed, int ownGoals, boolean started
) implements ScorablePlayerStats {
    public PlayerEntity getPlayer() { return player; }
    public int getGameweek() { return gameweek; }
    public int getMinutesPlayed() { return minutes; }
    public int getGoals() { return goals; }
    public int getAssists() { return assists; }
    public int getGoalsConceded() { return conceded; }
    public Integer getGoalsConcededAtRedCard() { return concededAtRed; }
    public int getYellowCards() { return yellowCards; }
    public int getRedCards() { return redCards; }
    public int getPenaltiesSaved() { return saved; }
    public int getPenaltiesMissed() { return missed; }
    public int getOwnGoals() { return ownGoals; }
    public boolean isStarted() { return started; }
    public int getPenaltiesConceded() { return fixtureRowId == null ? weeklyPenalties : 0; }

    static Map<Integer, Integer> totals(Stream<SeasonScoreRow> rows, LeagueScoringService scoring, LeagueEntity league) {
        Map<Integer, Integer> totals = new HashMap<>();
        var iterator = rows.iterator();
        SeasonScoreRow row = iterator.hasNext() ? iterator.next() : null;
        while (row != null) {
            SeasonScoreRow first = row;
            List<SeasonScoreRow> fixtures = new ArrayList<>(2);
            do {
                if (row.fixtureRowId != null) fixtures.add(row);
                row = iterator.hasNext() ? iterator.next() : null;
            } while (row != null && row.weekRowId.equals(first.weekRowId));
            int points = scoring.calculatePlayerGameweekPoints(first, fixtures, league);
            totals.merge(first.player.getId(), points, Integer::sum);
        }
        return totals;
    }
}
