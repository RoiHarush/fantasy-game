import { apiRequest } from "../../services/apiClient";
import { getClientInstanceId } from "./clientInstance";

export function getPushPublicKey() {
    return apiRequest("/api/notifications/push/public-key");
}

export function savePushSubscription(subscription) {
    return apiRequest("/api/notifications/push/subscriptions", {
        method: "PUT",
        body: { ...subscription.toJSON(), clientInstanceId: getClientInstanceId() },
    });
}

export function deletePushSubscription(endpoint) {
    return apiRequest("/api/notifications/push/subscriptions", {
        method: "DELETE",
        body: { endpoint },
    });
}

function base64UrlToUint8Array(value) {
    const padding = "=".repeat((4 - value.length % 4) % 4);
    const base64 = (value + padding).replaceAll("-", "+").replaceAll("_", "/");
    const raw = window.atob(base64);
    return Uint8Array.from(raw, (character) => character.charCodeAt(0));
}

async function currentServerKey() {
    const { publicKey } = await getPushPublicKey();
    const key = base64UrlToUint8Array(publicKey.trim());
    if (key.length !== 65 || key[0] !== 4) throw new Error("Invalid push configuration.");
    return key;
}

function needsRenewal(subscription, key) {
    const previous = subscription?.options?.applicationServerKey;
    if (!previous) return false; // Older browsers may not expose the key.
    const bytes = new Uint8Array(previous);
    return bytes.length !== key.length || bytes.some((byte, index) => byte !== key[index]);
}

export async function enablePushForCurrentDevice() {
    if (!("serviceWorker" in navigator) || !("PushManager" in window) || !("Notification" in window)) {
        throw new Error("Push notifications are not supported on this device.");
    }
    const permission = await Notification.requestPermission();
    if (permission !== "granted") {
        throw new Error(permission === "denied"
            ? "Notifications are blocked in your browser settings."
            : "Notification permission was not granted.");
    }
    const registration = await navigator.serviceWorker.register("/sw.js", { scope: "/" });
    const key = await currentServerKey();
    let existing = await registration.pushManager.getSubscription();
    if (needsRenewal(existing, key)) {
        // Only replace a mismatched subscription on an explicit enable/renew action.
        if (!await existing.unsubscribe()) {
            throw new Error("Could not renew this subscription. Please try again.");
        }
        await deletePushSubscription(existing.endpoint);
        existing = null;
    }
    const subscription = existing ?? await registration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: key,
    });
    await savePushSubscription(subscription);
    return subscription;
}

export async function disablePushForCurrentDevice({ notifyServer = true } = {}) {
    if (!("serviceWorker" in navigator)) return false;
    const registration = await navigator.serviceWorker.getRegistration("/");
    const subscription = await registration?.pushManager?.getSubscription();
    if (!subscription) return false;
    if (notifyServer) await deletePushSubscription(subscription.endpoint);
    await subscription.unsubscribe();
    return true;
}

export async function getCurrentPushState() {
    if (!("serviceWorker" in navigator) || !("PushManager" in window) || !("Notification" in window)) {
        return "unsupported";
    }
    if (Notification.permission === "denied") return "blocked";
    const registration = await navigator.serviceWorker.getRegistration("/");
    const subscription = await registration?.pushManager?.getSubscription();
    if (!subscription) return "disabled";
    if (subscription.options?.applicationServerKey) {
        // A temporary key lookup failure is not evidence of a stale subscription.
        const key = await currentServerKey().catch(() => null);
        if (key && needsRenewal(subscription, key)) return "renew";
    }
    return "enabled";
}

export async function syncExistingPushSubscription() {
    if (!("serviceWorker" in navigator) || Notification.permission !== "granted") return false;
    const registration = await navigator.serviceWorker.getRegistration("/");
    await registration?.update();
    const subscription = await registration?.pushManager?.getSubscription();
    if (!subscription) return false;
    await savePushSubscription(subscription);
    return true;
}
