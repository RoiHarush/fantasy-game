import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { apiRequest } from "../../services/apiClient";
import { enablePushForCurrentDevice, getCurrentPushState } from "./api";

vi.mock("../../services/apiClient", () => ({ apiRequest: vi.fn() }));

describe("device push registration", () => {
    const key = Uint8Array.from({ length: 65 }, (_, i) => i === 0 ? 4 : i);
    const subscription = {
        endpoint: "https://example.com/old",
        options: {},
        unsubscribe: vi.fn(),
        toJSON: () => ({ endpoint: "https://example.com/old" }),
    };
    const pushManager = { getSubscription: vi.fn(), subscribe: vi.fn() };

    beforeEach(() => {
        vi.stubGlobal("Notification", { permission: "granted", requestPermission: async () => "granted" });
        vi.stubGlobal("PushManager", class {});
        vi.stubGlobal("navigator", { serviceWorker: {
            register: async () => ({ pushManager }),
            getRegistration: async () => ({ pushManager }),
        } });
        subscription.options.applicationServerKey = key.slice().buffer;
        subscription.unsubscribe.mockResolvedValue(true);
        pushManager.getSubscription.mockResolvedValue(subscription);
        apiRequest.mockResolvedValue({ publicKey: btoa(String.fromCharCode(...key)) });
    });

    afterEach(() => {
        vi.unstubAllGlobals();
        vi.resetAllMocks();
    });

    it("leaves a matching or unavailable browser key alone", async () => {
        expect(await getCurrentPushState()).toBe("enabled");
        expect(await enablePushForCurrentDevice()).toBe(subscription);
        subscription.options.applicationServerKey = null;
        expect(await enablePushForCurrentDevice()).toBe(subscription);
        expect(subscription.unsubscribe).not.toHaveBeenCalled();
        expect(pushManager.subscribe).not.toHaveBeenCalled();
    });

    it("only replaces a mismatched key after explicit renewal", async () => {
        new Uint8Array(subscription.options.applicationServerKey)[20]++;
        expect(await getCurrentPushState()).toBe("renew");
        expect(subscription.unsubscribe).not.toHaveBeenCalled();
        const updated = { toJSON: () => ({ endpoint: "https://example.com/new" }) };
        pushManager.subscribe.mockResolvedValue(updated);
        expect(await enablePushForCurrentDevice()).toBe(updated);
        expect(subscription.unsubscribe).toHaveBeenCalledTimes(1);
        expect(pushManager.subscribe).toHaveBeenCalledWith({ userVisibleOnly: true, applicationServerKey: key });
        expect(apiRequest).toHaveBeenCalledWith("/api/notifications/push/subscriptions", {
            method: "DELETE", body: { endpoint: subscription.endpoint },
        });
        expect(apiRequest).toHaveBeenLastCalledWith("/api/notifications/push/subscriptions",
            expect.objectContaining({ method: "PUT", body: expect.objectContaining(updated.toJSON()) }));
    });

    it("keeps the subscription when server configuration is unavailable", async () => {
        apiRequest.mockRejectedValueOnce(new Error("offline"));
        expect(await getCurrentPushState()).toBe("enabled");
        apiRequest.mockResolvedValueOnce({ publicKey: "AAAA" });
        await expect(enablePushForCurrentDevice()).rejects.toThrow("Invalid push configuration");
        expect(subscription.unsubscribe).not.toHaveBeenCalled();
    });
});
