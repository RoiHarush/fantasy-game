package com.fantasy.domain.player;

public interface ScorablePlayerStats {
    PlayerEntity getPlayer();
    int getGameweek();
    int getMinutesPlayed();
    int getGoals();
    int getAssists();
    int getGoalsConceded();
    Integer getGoalsConcededAtRedCard();
    int getYellowCards();
    int getRedCards();
    int getPenaltiesSaved();
    int getPenaltiesMissed();
    int getOwnGoals();
    int getPenaltiesConceded();
    boolean isStarted();

    default int weeklyAssists() { return getAssists(); }
    default int weeklyPenalties() { return getPenaltiesConceded(); }

    default int getGoalsConcededForScoring() {
        Integer snapshot = getGoalsConcededAtRedCard();
        return getRedCards() > 0 && snapshot != null
                ? snapshot
                : getGoalsConceded();
    }
}
