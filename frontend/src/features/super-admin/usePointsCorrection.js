"use client";

import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { queryKeys } from "../../lib/query/keys";
import { getAdminPlayers, getPointsPreview, savePlayerPoints } from "./api";

export function useCorrectionPlayers(gameweek) {
    return useQuery({
        queryKey: queryKeys.adminPlayers,
        queryFn: ({ signal }) => getAdminPlayers({ signal }),
        enabled: Boolean(gameweek),
    });
}

export function usePointsCorrection(leagueId, gameweek, playerId, { onSuccess, onError }) {
    const client = useQueryClient();
    const queryKey = ["points-correction", leagueId, gameweek, playerId];
    const preview = useQuery({
        queryKey,
        queryFn: ({ signal }) => getPointsPreview({ leagueId, gameweek, playerId }, signal),
        gcTime: 0,
        staleTime: 0,
        refetchOnWindowFocus: false,
        retry: false,
    });
    const save = useMutation({
        mutationFn: savePlayerPoints,
        retry: false,
        onSuccess: result => {
            client.setQueryData(queryKey, result);
            onSuccess();
            const affected = new Set(["players", "player-stats", "player-match", "league-standings",
                "league-users", "points-history", "points-page", "squad-player-data", "players-of-the-week",
                "user-points", "user-total-points", "admin-users", "admin-user-details", "admin-players", "dream-team"]);
            client.invalidateQueries({ predicate: ({ queryKey: [key, area] }) =>
                affected.has(key) || (key === "admin" && area === "observe") });
        },
        onError,
    });
    return { preview, save };
}
