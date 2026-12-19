import { fireEvent, render, screen, cleanup } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, expect, it, vi } from "vitest";
import { getAdminPlayers, getPointsPreview, savePlayerPoints } from "./api";
import PlayerPointsPanel from "../../Components/Pages/superAdmin/PlayerPointsPanel";

vi.mock("./api", () => ({
    getAdminPlayers: vi.fn(), getPointsPreview: vi.fn(), savePlayerPoints: vi.fn(),
}));
vi.mock("../../Context/TeamsContext", () => ({ useTeamsContext: () => ({ teamsById: new Map() }) }));

const preview = {
    leagueId: 5, playerId: 119, gameweek: 11, playerName: "Costinha", basePoints: -3, currentPoints: -3,
    manager: { name: "Manager", userId: 4, multiplier: 2, role: "Captain", weekPoints: 40, totalPoints: 100 },
};

afterEach(() => {
    cleanup();
    vi.resetAllMocks();
});

async function open(data) {
    getAdminPlayers.mockResolvedValue([{ id: 119, viewName: "Costinha", position: "DEF" }]);
    getPointsPreview.mockResolvedValue(data);
    render(
        <QueryClientProvider client={new QueryClient()}>
            <PlayerPointsPanel league={{ id: 5, name: "Test" }}
                gameweeks={[{ id: 11, calculated: true }, { id: 12, calculated: false }]} />
        </QueryClientProvider>,
    );
    expect(screen.queryByText("Gameweek 12")).not.toBeInTheDocument();
    fireEvent.change(screen.getByLabelText("Gameweek"), { target: { value: "11" } });
    await screen.findByRole("option", { name: /Costinha/ });
    fireEvent.change(screen.getByLabelText("Player"), { target: { value: "119" } });
    return screen.findByLabelText("New player total");
}

it("previews the historical captain impact and sends the reviewed score only on confirmation", async () => {
    const input = await open(preview);
    fireEvent.change(input, { target: { value: "1.2" } });
    expect(screen.getByText("Review change")).toBeDisabled();
    fireEvent.change(input, { target: { value: "1" } });
    expect(screen.getByText("Gameweek 40 → 48 · Season 100 → 108")).toBeInTheDocument();
    fireEvent.click(screen.getByText("Review change"));
    fireEvent.click(screen.getByText("Cancel"));
    expect(savePlayerPoints).not.toHaveBeenCalled();
    fireEvent.click(screen.getByText("Review change"));
    savePlayerPoints.mockResolvedValue({ ...preview, currentPoints: 1, manager: { ...preview.manager, weekPoints: 48, totalPoints: 108 } });
    fireEvent.click(screen.getByText("Confirm correction"));
    await screen.findByText(/Saved\./);
    expect(savePlayerPoints.mock.calls[0][0]).toEqual({ expected: preview, targetPoints: "1" });
    fireEvent.click(screen.getByText("Restore calculated points"));
    expect(screen.getByLabelText("New player total")).toHaveValue("-3");
    expect(screen.getByText("Gameweek 48 → 40 · Season 108 → 100")).toBeInTheDocument();
});

it("shows unowned players and clears confirmation when selection changes", async () => {
    const input = await open({ ...preview, manager: null });
    expect(screen.getByText(/No manager owned/)).toBeInTheDocument();
    fireEvent.change(input, { target: { value: "-2" } });
    fireEvent.click(screen.getByText("Review change"));
    fireEvent.change(screen.getByLabelText("Search players"), { target: { value: "another" } });
    expect(screen.queryByText("Confirm correction")).not.toBeInTheDocument();
    expect(savePlayerPoints).not.toHaveBeenCalled();
});
