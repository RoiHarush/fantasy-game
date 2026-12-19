"use client";

import { useState } from "react";
import { useTeamsContext } from "../../../Context/TeamsContext";
import { useCorrectionPlayers, usePointsCorrection } from "../../../features/super-admin/usePointsCorrection";
import { Button } from "../../../shared/ui/Button";

const field = "mt-1 block min-h-11 w-full min-w-0 rounded-xl border border-app-border bg-app-surface-muted px-3 text-sm font-normal text-app-foreground";
const signed = value => value > 0 ? `+${value}` : String(value);

export default function PlayerPointsPanel({ league, gameweeks, loading, error }) {
    const [gameweek, setGameweek] = useState("");
    const [search, setSearch] = useState("");
    const [playerId, setPlayerId] = useState("");
    const { teamsById } = useTeamsContext();
    const players = useCorrectionPlayers(gameweek);
    const weeks = gameweeks.filter(week => week.calculated).sort((a, b) => b.id - a.id);
    const term = search.toLowerCase().trim();
    const choices = (players.data ?? []).filter(player =>
        [player.viewName, player.firstName, player.lastName, player.id].some(value =>
            String(value ?? "").toLowerCase().includes(term)));

    return (
        <section className="border-t border-app-border py-6" aria-labelledby="player-points-title">
            <h2 className="text-xl font-black" id="player-points-title">Player points correction</h2>
            <p className="mb-4 mt-1 text-sm text-app-muted">
                Adjust one finalized gameweek in {league.name}. The saved lineup determines whose points change.
            </p>
            <div className="grid gap-3 text-sm font-semibold sm:grid-cols-[1fr_1fr_1.5fr]">
                <label>Gameweek
                    <select className={field} value={gameweek} disabled={!weeks.length}
                        onChange={event => setGameweek(event.target.value)}>
                        <option value="">{loading ? "Loading…" : weeks.length ? "Choose a week" : "No finalized weeks"}</option>
                        {weeks.map(week => <option key={week.id} value={week.id}>Gameweek {week.id}</option>)}
                    </select>
                </label>
                <label>Search players
                    <input className={field} type="search" placeholder="Name or ID" disabled={!gameweek} value={search}
                        onChange={event => { setSearch(event.target.value); setPlayerId(""); }} />
                </label>
                <label className="min-w-0">Player
                    <select className={field} disabled={!gameweek || !choices.length} value={playerId}
                        onChange={event => setPlayerId(event.target.value)}>
                        <option value="">{gameweek && players.isPending ? "Loading…" : term && !choices.length ? "No matches" : "Choose a player"}</option>
                        {choices.map(player => <option key={player.id} value={player.id}>
                            {player.viewName} · {teamsById.get(String(player.teamId))?.shortName ?? player.position} · #{player.id}
                        </option>)}
                    </select>
                </label>
            </div>
            {(error || players.error) && <p role="alert">{error || players.error.message}</p>}
            {gameweek && playerId && (
                <CorrectionEditor key={`${gameweek}-${playerId}`} league={league} gameweek={gameweek} playerId={playerId} />
            )}
        </section>
    );
}

function CorrectionEditor({ league, gameweek, playerId }) {
    const [target, setTarget] = useState("");
    const [review, setReview] = useState(null);
    const { preview, save } = usePointsCorrection(league.id, gameweek, playerId, {
        onSuccess: () => { setTarget(""); setReview(null); },
        onError: () => setReview(null),
    });
    if (preview.isPending) return <p role="status">Loading historical scores…</p>;
    if (preview.error) return <p role="alert" className="mt-3 text-app-danger-foreground">{preview.error.message}</p>;
    const data = review ?? preview.data;
    const valid = /^-?[0-9]{1,3}$/.test(target);
    const delta = valid ? Number(target) - data.currentPoints : 0;
    const manager = data.manager;
    const impact = delta * (manager?.multiplier ?? 0);
    function edit(value) {
        save.reset();
        setTarget(value);
    }
    return (
        <div className="mt-4 space-y-3 rounded-2xl border border-app-border bg-app-surface p-4 text-sm">
            <h3 className="font-bold">{data.playerName} · GW {gameweek} · {league.name}</h3>
            <p>Calculated {data.basePoints} · Adjustment {signed(data.currentPoints - data.basePoints)} · Current {data.currentPoints}</p>
            {!review && (
                <div className="flex flex-wrap items-end gap-2">
                    <label className="font-semibold">New player total
                        <input className={field} value={target} placeholder={String(data.currentPoints)}
                            onChange={event => edit(event.target.value)} />
                    </label>
                    {data.currentPoints !== data.basePoints && (
                        <Button variant="secondary" onClick={() => edit(String(data.basePoints))}>Restore calculated points</Button>
                    )}
                </div>
            )}
            {target && !valid && <p role="alert">Enter a whole number from -999 to 999.</p>}
            {manager ? (
                <div className="space-y-1 rounded-xl bg-app-surface-muted p-3 tabular-nums">
                    <p className="font-semibold">{manager.name} · #{manager.userId} · {manager.role} ×{manager.multiplier}</p>
                    <p>Gameweek {manager.weekPoints} → {manager.weekPoints + impact} · Season {manager.totalPoints} → {manager.totalPoints + impact}</p>
                </div>
            ) : <p>No manager owned this player in GW {gameweek}. Only the player score will change.</p>}
            {review && <p className="font-bold">Player {data.currentPoints} → {target} ({signed(delta)}) · Manager {signed(impact)}</p>}
            {save.error && <p role="alert" className="text-app-danger-foreground">{save.error.message}</p>}
            {save.isSuccess && <p role="status" className="text-app-positive-foreground">Saved. {data.playerName} now has {data.currentPoints} points in GW {gameweek}.</p>}
            <div className="flex flex-wrap gap-2">
                {review ? (
                    <>
                        <Button disabled={save.isPending} onClick={() => save.mutate({ expected: review, targetPoints: target })}>
                            {save.isPending ? "Saving…" : "Confirm correction"}
                        </Button>
                        <Button variant="ghost" disabled={save.isPending} onClick={() => setReview(null)}>Cancel</Button>
                    </>
                ) : (
                    <>
                        <Button disabled={!delta || preview.isFetching || save.isError} onClick={() => setReview(data)}>Review change</Button>
                        <Button variant="ghost" disabled={preview.isFetching} onClick={() => { edit(""); preview.refetch(); }}>Refresh scores</Button>
                    </>
                )}
            </div>
        </div>
    );
}
