CREATE TABLE league_player_points_adjustments (
    league_id BIGINT NOT NULL REFERENCES leagues(id) ON DELETE CASCADE,
    player_gameweek_key VARCHAR(32) NOT NULL,
    points_adjustment INTEGER NOT NULL,
    PRIMARY KEY (league_id, player_gameweek_key)
);
