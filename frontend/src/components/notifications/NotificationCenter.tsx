"use client";

import React, { useEffect, useState, useCallback, useRef } from "react";
import { useRouter } from "next/navigation";
import {
  Bell,
  CheckCheck,
  Radio,
  Settings,
  Webhook,
  Plus,
  Trash2,
  X,
  Loader2,
} from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { RelativeTime } from "@/components/ui/relative-time";
import { useToast } from "@/components/ui/toast";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";

export interface NotificationItem {
  id: string;
  category: string;
  title: string;
  body: string;
  entityType?: string;
  entityId?: string;
  linkPath?: string;
  readAt?: string | null;
  createdAt: string;
}

interface OutboundWebhookItem {
  id: string;
  url: string;
  events: string[];
  active: boolean;
  createdAt: string;
}

interface Props {
  workspaceKey: string;
}

export const NotificationCenter: React.FC<Props> = ({ workspaceKey }) => {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<"inbox" | "prefs" | "webhooks">("inbox");
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [sseConnected, setSseConnected] = useState(false);
  const [webhooks, setWebhooks] = useState<OutboundWebhookItem[]>([]);
  const [newWebhookUrl, setNewWebhookUrl] = useState("");
  const [creatingWebhook, setCreatingWebhook] = useState(false);
  const [deletingWebhook, setDeletingWebhook] = useState<OutboundWebhookItem | null>(null);
  const [deletingPending, setDeletingPending] = useState(false);
  const [channelStates, setChannelStates] = useState<Record<string, boolean>>({});
  const [updatingChannel, setUpdatingChannel] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const containerRef = useRef<HTMLDivElement>(null);
  const inboxSeqRef = useRef(0);

  const loadInbox = useCallback(async () => {
    const seq = ++inboxSeqRef.current;
    try {
      const data = await apiClient.get<{ items: NotificationItem[]; unreadCount: number } | NotificationItem[]>(
        "/api/v1/notifications?limit=30"
      );
      if (seq !== inboxSeqRef.current) return;
      if (Array.isArray(data)) {
        setNotifications(data);
        setUnreadCount(data.filter((n) => !n.readAt).length);
      } else {
        const items = Array.isArray(data?.items) ? data.items : [];
        setNotifications(items);
        setUnreadCount(typeof data?.unreadCount === "number" ? data.unreadCount : items.filter((n) => !n.readAt).length);
      }
    } catch (err) {
      if (seq === inboxSeqRef.current) {
        console.warn("Notifications inbox unavailable:", err);
      }
    }
  }, []);

  const loadWebhooks = useCallback(async () => {
    try {
      const list = await apiClient.get<OutboundWebhookItem[]>("/api/v1/webhooks/outbound");
      setWebhooks(Array.isArray(list) ? list : []);
    } catch (err) {
      console.warn("Failed to load outbound webhooks:", err);
      setError(formatUserError(err, "Unable to load outbound webhooks."));
      setWebhooks([]);
    }
  }, []);

  const loadPreferences = useCallback(async () => {
    try {
      const list = await apiClient.get<
        Array<{ channel: string; eventType?: string; enabled: boolean }>
      >("/api/v1/notifications/preferences");
      if (Array.isArray(list)) {
        const next: Record<string, boolean> = {};
        for (const pref of list) {
          if (pref?.channel && (!pref.eventType || pref.eventType === "*")) {
            next[pref.channel.toUpperCase()] = Boolean(pref.enabled);
          }
        }
        setChannelStates(next);
      }
    } catch (err) {
      console.warn("Failed to load notification preferences:", err);
      setError(formatUserError(err, "Unable to load notification preferences."));
    }
  }, []);

  useEffect(() => {
    setNotifications([]);
    setUnreadCount(0);
    setWebhooks([]);
    setChannelStates({});
    setError(null);
    void loadInbox();
  }, [loadInbox, workspaceKey]);

  useEffect(() => {
    if (open && tab === "webhooks") {
      void loadWebhooks();
    } else if (open && tab === "prefs") {
      void loadPreferences();
    }
  }, [open, tab, loadWebhooks, loadPreferences]);

  useEffect(() => {
    const token = apiClient.getAccessToken();
    if (!token) return;
    const controller = new AbortController();
    let backoffMs = 1500;
    let active = true;
    let retryTimer: ReturnType<typeof setTimeout> | null = null;

    const waitBackoff = (ms: number) =>
      new Promise<void>((resolve) => {
        if (!active || controller.signal.aborted) {
          resolve();
          return;
        }
        const onAbort = () => {
          if (retryTimer) {
            clearTimeout(retryTimer);
            retryTimer = null;
          }
          controller.signal.removeEventListener("abort", onAbort);
          resolve();
        };
        retryTimer = setTimeout(() => {
          retryTimer = null;
          controller.signal.removeEventListener("abort", onAbort);
          resolve();
        }, ms);
        controller.signal.addEventListener("abort", onAbort, { once: true });
      });

    const connect = async () => {
      while (active && !controller.signal.aborted) {
        try {
          const streamPath = "/api/v1/notifications/stream";
          const headers = apiClient.getStreamHeaders(streamPath);
          headers.set("Accept", "text/event-stream");
          const res = await fetch(`${apiClient.getBaseUrl()}${streamPath}`, {
            headers,
            signal: controller.signal,
          });
          if (res.status === 401 || res.status === 403 || res.status === 404) {
            setSseConnected(false);
            return;
          }
          if (!res.ok || !res.body) {
            throw new Error(`HTTP ${res.status}`);
          }
          backoffMs = 1500;
          setSseConnected(true);
          const reader = res.body.getReader();
          const decoder = new TextDecoder();
          let buffer = "";
          while (active && !controller.signal.aborted) {
            const { done, value } = await reader.read();
            if (done) break;
            buffer += decoder.decode(value, { stream: true });
            const frames = buffer.split(/\r?\n\r?\n/);
            buffer = frames.pop() || "";
            for (const frame of frames) {
              const lines = frame.split(/\r?\n/);
              for (const line of lines) {
                if (line.startsWith("data:")) {
                  const payloadText = line.slice(5).trim();
                  if (!payloadText || payloadText === "connected") continue;
                  try {
                    const item = JSON.parse(payloadText) as NotificationItem;
                    if (item?.id) {
                      setNotifications((prev) => [item, ...prev.filter((p) => p.id !== item.id)]);
                      if (!item.readAt) setUnreadCount((c) => c + 1);
                    }
                  } catch {
                    // Heartbeat or plain event
                  }
                }
              }
            }
          }
        } catch {
          // Transient disconnect; retry with exponential backoff
        } finally {
          setSseConnected(false);
        }
        if (!active || controller.signal.aborted) break;
        await waitBackoff(backoffMs);
        backoffMs = Math.min(30000, backoffMs * 2);
      }
    };

    void connect();
    return () => {
      active = false;
      controller.abort();
      if (retryTimer) clearTimeout(retryTimer);
    };
  }, [workspaceKey]);

  useEffect(() => {
    if (!open) return;
    const onOutside = (e: MouseEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    const onEsc = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    document.addEventListener("mousedown", onOutside);
    document.addEventListener("keydown", onEsc);
    return () => {
      document.removeEventListener("mousedown", onOutside);
      document.removeEventListener("keydown", onEsc);
    };
  }, [open]);

  const handleMarkRead = async (item: NotificationItem) => {
    try {
      if (!item.readAt) {
        await apiClient.patch(`/api/v1/notifications/${item.id}/read`, {});
        setNotifications((prev) =>
          prev.map((n) => (n.id === item.id ? { ...n, readAt: new Date().toISOString() } : n))
        );
        setUnreadCount((c) => Math.max(0, c - 1));
      }
      if (item.linkPath) {
        setOpen(false);
        router.push(item.linkPath);
      }
    } catch (err) {
      setError(formatUserError(err, "Failed to update notification"));
    }
  };

  const handleMarkAllRead = async () => {
    try {
      await apiClient.post("/api/v1/notifications/read-all", {});
      const now = new Date().toISOString();
      setNotifications((prev) => prev.map((n) => ({ ...n, readAt: n.readAt || now })));
      setUnreadCount(0);
      toast.success("All notifications marked as read.");
    } catch (err) {
      setError(formatUserError(err, "Failed to mark all notifications read"));
    }
  };

  const handleTogglePreference = async (channel: string, eventType: string, enabled: boolean) => {
    setUpdatingChannel(channel);
    setError(null);
    try {
      await apiClient.put("/api/v1/notifications/preferences", {
        preferences: [{ channel, eventType, enabled, webhookUrl: null }],
      });
      setChannelStates((prev) => ({ ...prev, [channel]: enabled }));
      toast.success(`${channel} notifications ${enabled ? "enabled" : "muted"}.`);
    } catch (err) {
      setError(formatUserError(err, "Failed to update preference"));
    } finally {
      setUpdatingChannel(null);
    }
  };

  const handleCreateWebhook = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!newWebhookUrl.trim()) return;
    setCreatingWebhook(true);
    try {
      const created = await apiClient.post<OutboundWebhookItem>("/api/v1/webhooks/outbound", {
        url: newWebhookUrl.trim(),
        events: ["*"],
      });
      setWebhooks((prev) => [created, ...prev]);
      setNewWebhookUrl("");
      toast.success("Outbound webhook registered with an auto-generated signing secret.");
    } catch (err) {
      setError(formatUserError(err, "Failed to register outbound webhook (SSRF validation applies)"));
    } finally {
      setCreatingWebhook(false);
    }
  };

  const handleConfirmDeleteWebhook = async () => {
    if (!deletingWebhook) return;
    setDeletingPending(true);
    try {
      await apiClient.delete(`/api/v1/webhooks/outbound/${deletingWebhook.id}`);
      setWebhooks((prev) => prev.filter((w) => w.id !== deletingWebhook.id));
      toast.success("Outbound webhook removed.");
      setDeletingWebhook(null);
    } catch (err) {
      setError(formatUserError(err, "Failed to delete webhook"));
    } finally {
      setDeletingPending(false);
    }
  };

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        onClick={() => setOpen((p) => !p)}
        className="relative flex h-8 w-8 sm:h-7 sm:w-7 items-center justify-center rounded-md border border-[#26262C] bg-[#0E0E11] text-zinc-300 hover:text-white hover:bg-[#141418] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-zinc-400 transition-colors cursor-pointer"
        title="Notifications & Webhooks"
        aria-label="Open notifications hub"
        aria-expanded={open}
      >
        <Bell className="h-3.5 w-3.5" />
        {unreadCount > 0 && (
          <span className="absolute -top-1 -right-1 flex h-3.5 min-w-[14px] items-center justify-center rounded-full bg-rose-500 px-1 font-mono text-[9px] font-bold text-white">
            {unreadCount > 99 ? "99+" : unreadCount}
          </span>
        )}
      </button>

      {open && (
        <div
          role="dialog"
          aria-label="Notification Hub"
          className="fixed right-3 top-14 sm:absolute sm:right-0 sm:top-auto sm:mt-1.5 w-[calc(100vw-1.5rem)] sm:w-96 rounded-lg border border-[#26262C] bg-[#0E0E11] shadow-2xl z-50 overflow-hidden"
        >
          <div className="flex items-center justify-between border-b border-[#1C1C21] px-3 py-2">
            <div className="flex items-center gap-2">
              <span className="text-xs font-semibold text-zinc-100">Notification Hub</span>
              {sseConnected && (
                <span className="inline-flex items-center gap-1 rounded border border-emerald-500/35 bg-emerald-950/30 px-1.5 py-0.5 font-mono text-[9px] text-emerald-300">
                  <Radio className="h-2.5 w-2.5" /> LIVE
                </span>
              )}
            </div>
            <div className="flex items-center gap-1.5">
              {tab === "inbox" && unreadCount > 0 && (
                <button
                  type="button"
                  onClick={() => void handleMarkAllRead()}
                  className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-[10px] text-zinc-300 hover:bg-[#141418] cursor-pointer"
                >
                  <CheckCheck className="h-3 w-3" /> Read all
                </button>
              )}
              <button
                type="button"
                onClick={() => setOpen(false)}
                aria-label="Close notifications"
                className="rounded p-0.5 text-zinc-400 hover:text-zinc-100 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 cursor-pointer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          <div className="flex border-b border-[#1C1C21] bg-[#0B0B0E] text-[11px]" role="tablist">
            <button
              type="button"
              role="tab"
              aria-selected={tab === "inbox"}
              onClick={() => setTab("inbox")}
              className={`flex-1 py-1.5 font-medium cursor-pointer ${
                tab === "inbox" ? "border-b-2 border-zinc-100 text-zinc-100" : "text-zinc-400 hover:text-zinc-200"
              }`}
            >
              Inbox ({unreadCount})
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === "prefs"}
              onClick={() => setTab("prefs")}
              className={`flex-1 py-1.5 font-medium flex items-center justify-center gap-1 cursor-pointer ${
                tab === "prefs" ? "border-b-2 border-zinc-100 text-zinc-100" : "text-zinc-400 hover:text-zinc-200"
              }`}
            >
              <Settings className="h-3 w-3" /> Channels
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={tab === "webhooks"}
              onClick={() => setTab("webhooks")}
              className={`flex-1 py-1.5 font-medium flex items-center justify-center gap-1 cursor-pointer ${
                tab === "webhooks" ? "border-b-2 border-zinc-100 text-zinc-100" : "text-zinc-400 hover:text-zinc-200"
              }`}
            >
              <Webhook className="h-3 w-3" /> Webhooks
            </button>
          </div>

          {error && (
            <div role="alert" className="bg-rose-950/30 border-b border-rose-900/50 px-3 py-1.5 text-[11px] text-rose-200">
              {error}
            </div>
          )}

          <div className="max-h-80 overflow-y-auto p-2.5 space-y-2">
            {tab === "inbox" &&
              (notifications.length === 0 ? (
                <div className="py-8 text-center text-xs text-zinc-400">
                  No notifications yet. Events from tasks, quality gates, PRs, and AI reviews appear here live.
                </div>
              ) : (
                notifications.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => void handleMarkRead(item)}
                    className={`w-full rounded-md border p-2.5 text-left transition-colors focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-zinc-400 cursor-pointer ${
                      item.readAt
                        ? "border-[#1C1C21] bg-[#0B0B0E] text-zinc-400"
                        : "border-[#26262C] bg-[#141418] text-zinc-200 hover:border-zinc-600"
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-[10px] uppercase text-sky-300">{item.category}</span>
                      <RelativeTime value={item.createdAt} className="text-[10px]" />
                    </div>
                    <div className="mt-1 text-xs font-medium text-zinc-100">{item.title}</div>
                    <p className="mt-0.5 text-[11px] text-zinc-400 line-clamp-2">{item.body}</p>
                  </button>
                ))
              ))}

            {tab === "prefs" && (
              <div className="space-y-2 text-xs">
                <p className="text-[11px] text-zinc-400">Toggle notification delivery per channel:</p>
                {["IN_APP", "EMAIL", "SLACK", "TEAMS"].map((channel) => {
                  const status = channelStates[channel];
                  const busy = updatingChannel === channel;
                  return (
                    <div
                      key={channel}
                      className="flex items-center justify-between rounded border border-[#1C1C21] bg-[#141418] px-3 py-2"
                    >
                      <div className="flex items-center gap-2">
                        <span className="font-mono text-[11px] text-zinc-100">{channel}</span>
                        {status !== undefined && (
                          <span
                            className={`font-mono text-[9px] ${
                              status ? "text-emerald-300" : "text-zinc-400"
                            }`}
                          >
                            {status ? "ON" : "MUTED"}
                          </span>
                        )}
                      </div>
                      <div className="flex gap-1.5">
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => void handleTogglePreference(channel, "*", true)}
                          className={`rounded border px-2 py-0.5 text-[10px] cursor-pointer disabled:opacity-50 ${
                            status === true
                              ? "border-emerald-400/60 bg-emerald-950/50 text-emerald-200"
                              : "border-emerald-500/35 bg-emerald-950/25 text-emerald-300 hover:bg-emerald-950/45"
                          }`}
                        >
                          Enable
                        </button>
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => void handleTogglePreference(channel, "*", false)}
                          className={`rounded border px-2 py-0.5 text-[10px] cursor-pointer disabled:opacity-50 ${
                            status === false
                              ? "border-zinc-500 bg-zinc-800 text-zinc-100"
                              : "border-[#26262C] bg-[#09090B] text-zinc-300 hover:bg-zinc-900"
                          }`}
                        >
                          Mute
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}

            {tab === "webhooks" && (
              <div className="space-y-3 text-xs">
                <form
                  onSubmit={(e) => void handleCreateWebhook(e)}
                  className="space-y-2 rounded border border-[#1C1C21] bg-[#141418] p-2.5"
                >
                  <Input
                    type="url"
                    aria-label="Webhook endpoint URL"
                    placeholder="https://hooks.example.com/forgeai"
                    value={newWebhookUrl}
                    onChange={(e) => setNewWebhookUrl(e.target.value)}
                    required
                  />
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-[10px] text-zinc-400">
                      An HMAC-SHA256 signing secret is generated automatically.
                    </span>
                    <Button type="submit" size="sm" disabled={creatingWebhook} className="h-8 px-2.5 text-xs shrink-0 gap-1">
                      {creatingWebhook ? <Loader2 className="h-3 w-3 animate-spin" /> : <Plus className="h-3 w-3" />}
                      Add
                    </Button>
                  </div>
                </form>

                {webhooks.length === 0 ? (
                  <div className="py-4 text-center text-[11px] text-zinc-400">
                    No outbound webhooks configured for this workspace.
                  </div>
                ) : (
                  webhooks.map((wh) => (
                    <div
                      key={wh.id}
                      className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#141418] px-2.5 py-2"
                    >
                      <div className="min-w-0">
                        <div className="truncate font-mono text-[11px] text-zinc-100">{wh.url}</div>
                        <div className="text-[10px] text-zinc-400">
                          HMAC-SHA256 · {wh.active ? "Active" : "Paused"}
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => setDeletingWebhook(wh)}
                        className="rounded p-1 text-zinc-400 hover:text-rose-300 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-rose-400 cursor-pointer"
                        aria-label={`Delete webhook ${wh.url}`}
                      >
                        <Trash2 className="h-3.5 w-3.5" />
                      </button>
                    </div>
                  ))
                )}
              </div>
            )}
          </div>
        </div>
      )}

      <ConfirmDialog
        open={Boolean(deletingWebhook)}
        onOpenChange={(next) => !next && setDeletingWebhook(null)}
        title="Delete outbound webhook?"
        description={
          <>
            Stop dispatching ForgeAI events to{" "}
            <span className="font-mono text-zinc-100">{deletingWebhook?.url}</span>? This cannot be undone.
          </>
        }
        confirmLabel="Delete Webhook"
        isPending={deletingPending}
        onConfirm={handleConfirmDeleteWebhook}
      />
    </div>
  );
};
