ALTER TABLE player_gameweek_stats
    ADD COLUMN IF NOT EXISTS goals_conceded_at_red_card INTEGER;

ALTER TABLE player_fixture_stats
    ADD COLUMN IF NOT EXISTS goals_conceded_at_red_card INTEGER;
