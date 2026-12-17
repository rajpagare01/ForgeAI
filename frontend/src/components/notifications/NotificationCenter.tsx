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
} from "lucide-react";
import { apiClient, formatUserError } from "@/lib/api-client";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";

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
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<"inbox" | "prefs" | "webhooks">("inbox");
  const [notifications, setNotifications] = useState<NotificationItem[]>([]);
  const [unreadCount, setUnreadCount] = useState(0);
  const [sseConnected, setSseConnected] = useState(false);
  const [webhooks, setWebhooks] = useState<OutboundWebhookItem[]>([]);
  const [newWebhookUrl, setNewWebhookUrl] = useState("");
  const [newWebhookSecret, setNewWebhookSecret] = useState("");
  const [error, setError] = useState<string | null>(null);
  const containerRef = useRef<HTMLDivElement>(null);

  const loadInbox = useCallback(async () => {
    try {
      const data = await apiClient.get<{ items: NotificationItem[]; unreadCount: number } | NotificationItem[]>(
        "/api/v1/notifications?limit=30"
      );
      if (Array.isArray(data)) {
        setNotifications(data);
        setUnreadCount(data.filter((n) => !n.readAt).length);
      } else {
        const items = data?.items || [];
        setNotifications(items);
        setUnreadCount(typeof data?.unreadCount === "number" ? data.unreadCount : items.filter((n) => !n.readAt).length);
      }
    } catch {
      // Degrade cleanly if notifications endpoint is unavailable in isolated test environments
    }
  }, []);

  const loadWebhooks = useCallback(async () => {
    try {
      const list = await apiClient.get<OutboundWebhookItem[]>("/api/v1/webhooks/outbound");
      setWebhooks(Array.isArray(list) ? list : []);
    } catch {
      setWebhooks([]);
    }
  }, []);

  useEffect(() => {
    void loadInbox();
  }, [loadInbox, workspaceKey]);

  useEffect(() => {
    if (open && tab === "webhooks") {
      void loadWebhooks();
    }
  }, [open, tab, loadWebhooks]);

  useEffect(() => {
    const token = apiClient.getAccessToken();
    if (!token) return;
    const controller = new AbortController();
    let backoffMs = 1500;
    let active = true;

    const connect = async () => {
      while (active && !controller.signal.aborted) {
        try {
          const url = `${apiClient.getBaseUrl()}/api/v1/notifications/stream`;
          const headers: Record<string, string> = {
            Accept: "text/event-stream",
            Authorization: `Bearer ${token}`,
          };
          const res = await fetch(url, { headers, signal: controller.signal });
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
                    const item = JSON.parse(payloadText);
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
          // Exponential backoff reconnect
        } finally {
          setSseConnected(false);
        }
        if (!active || controller.signal.aborted) break;
        await new Promise((r) => setTimeout(r, backoffMs));
        backoffMs = Math.min(30000, backoffMs * 2);
      }
    };

    void connect();
    return () => {
      active = false;
      controller.abort();
    };
  }, [workspaceKey]);

  useEffect(() => {
    const onOutside = (e: MouseEvent) => {
      if (open && containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", onOutside);
    return () => document.removeEventListener("mousedown", onOutside);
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
    } catch (err) {
      setError(formatUserError(err, "Failed to mark all notifications read"));
    }
  };

  const handleTogglePreference = async (channel: string, eventType: string, enabled: boolean) => {
    try {
      await apiClient.put("/api/v1/notifications/preferences", { channel, eventType, enabled });
    } catch (err) {
      setError(formatUserError(err, "Failed to update preference"));
    }
  };

  const handleCreateWebhook = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!newWebhookUrl.trim()) return;
    try {
      const created = await apiClient.post<OutboundWebhookItem>("/api/v1/webhooks/outbound", {
        url: newWebhookUrl.trim(),
        secret: newWebhookSecret.trim() || undefined,
        events: ["*"],
      });
      setWebhooks((prev) => [created, ...prev]);
      setNewWebhookUrl("");
      setNewWebhookSecret("");
    } catch (err) {
      setError(formatUserError(err, "Failed to register outbound webhook (SSRF validation applies)"));
    }
  };

  const handleDeleteWebhook = async (id: string) => {
    try {
      await apiClient.delete(`/api/v1/webhooks/outbound/${id}`);
      setWebhooks((prev) => prev.filter((w) => w.id !== id));
    } catch (err) {
      setError(formatUserError(err, "Failed to delete webhook"));
    }
  };

  return (
    <div ref={containerRef} className="relative">
      <button
        type="button"
        onClick={() => setOpen((p) => !p)}
        className="relative flex h-7 w-7 items-center justify-center rounded-md border border-[#26262C] bg-[#0E0E11] text-zinc-400 hover:text-zinc-200 hover:bg-[#141418] transition-colors cursor-pointer"
        title="Notifications & Webhooks"
        aria-label="Open notifications hub"
      >
        <Bell className="h-3.5 w-3.5" />
        {unreadCount > 0 && (
          <span className="absolute -top-1 -right-1 flex h-3.5 min-w-[14px] items-center justify-center rounded-full bg-rose-500 px-1 font-mono text-[9px] font-bold text-white">
            {unreadCount > 99 ? "99+" : unreadCount}
          </span>
        )}
      </button>

      {open && (
        <div className="absolute right-0 mt-1.5 w-96 rounded-lg border border-[#26262C] bg-[#0E0E11] shadow-2xl z-50 overflow-hidden">
          <div className="flex items-center justify-between border-b border-[#1C1C21] px-3 py-2">
            <div className="flex items-center gap-2">
              <span className="text-xs font-semibold text-zinc-100">Notification Hub</span>
              {sseConnected && (
                <span className="inline-flex items-center gap-1 rounded border border-emerald-500/30 bg-emerald-950/20 px-1.5 py-0.2 font-mono text-[9px] text-emerald-400">
                  <Radio className="h-2.5 w-2.5" /> LIVE
                </span>
              )}
            </div>
            <div className="flex items-center gap-1.5">
              {tab === "inbox" && unreadCount > 0 && (
                <button
                  type="button"
                  onClick={handleMarkAllRead}
                  className="inline-flex items-center gap-1 rounded px-1.5 py-0.5 text-[10px] text-zinc-300 hover:bg-[#141418] cursor-pointer"
                >
                  <CheckCheck className="h-3 w-3" /> Read all
                </button>
              )}
              <button
                type="button"
                onClick={() => setOpen(false)}
                className="rounded p-0.5 text-zinc-500 hover:text-zinc-200 cursor-pointer"
              >
                <X className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>

          <div className="flex border-b border-[#1C1C21] bg-[#0B0B0E] text-[11px]">
            <button
              type="button"
              onClick={() => setTab("inbox")}
              className={`flex-1 py-1.5 font-medium cursor-pointer ${
                tab === "inbox" ? "border-b-2 border-zinc-100 text-zinc-100" : "text-zinc-500 hover:text-zinc-300"
              }`}
            >
              Inbox ({unreadCount})
            </button>
            <button
              type="button"
              onClick={() => setTab("prefs")}
              className={`flex-1 py-1.5 font-medium flex items-center justify-center gap-1 cursor-pointer ${
                tab === "prefs" ? "border-b-2 border-zinc-100 text-zinc-100" : "text-zinc-500 hover:text-zinc-300"
              }`}
            >
              <Settings className="h-3 w-3" /> Channels
            </button>
            <button
              type="button"
              onClick={() => setTab("webhooks")}
              className={`flex-1 py-1.5 font-medium flex items-center justify-center gap-1 cursor-pointer ${
                tab === "webhooks" ? "border-b-2 border-zinc-100 text-zinc-100" : "text-zinc-500 hover:text-zinc-300"
              }`}
            >
              <Webhook className="h-3 w-3" /> Webhooks
            </button>
          </div>

          {error && (
            <div className="bg-rose-950/30 border-b border-rose-900/50 px-3 py-1.5 text-[11px] text-rose-300">
              {error}
            </div>
          )}

          <div className="max-h-80 overflow-y-auto p-2.5 space-y-2">
            {tab === "inbox" && (
              notifications.length === 0 ? (
                <div className="py-8 text-center text-xs text-zinc-500">
                  No notifications yet. Events from tasks, quality gates, PRs, and AI reviews appear here live.
                </div>
              ) : (
                notifications.map((item) => (
                  <button
                    key={item.id}
                    type="button"
                    onClick={() => handleMarkRead(item)}
                    className={`w-full rounded-md border p-2.5 text-left transition-colors cursor-pointer ${
                      item.readAt
                        ? "border-[#1C1C21] bg-[#0B0B0E] text-zinc-400"
                        : "border-[#26262C] bg-[#141418] text-zinc-200 hover:border-zinc-600"
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <span className="font-mono text-[10px] uppercase text-sky-400">{item.category}</span>
                      <span className="font-mono text-[10px] text-zinc-500">
                        {new Date(item.createdAt).toLocaleTimeString()}
                      </span>
                    </div>
                    <div className="mt-1 text-xs font-medium text-zinc-100">{item.title}</div>
                    <p className="mt-0.5 text-[11px] text-zinc-400 line-clamp-2">{item.body}</p>
                  </button>
                ))
              )
            )}

            {tab === "prefs" && (
              <div className="space-y-2 text-xs">
                <p className="text-[11px] text-zinc-400">Toggle notification delivery per channel:</p>
                {["IN_APP", "EMAIL", "SLACK", "TEAMS"].map((channel) => (
                  <div
                    key={channel}
                    className="flex items-center justify-between rounded border border-[#1C1C21] bg-[#141418] px-3 py-2"
                  >
                    <span className="font-mono text-[11px] text-zinc-200">{channel}</span>
                    <div className="flex gap-1.5">
                      <button
                        type="button"
                        onClick={() => handleTogglePreference(channel, "*", true)}
                        className="rounded border border-emerald-500/30 bg-emerald-950/30 px-2 py-0.5 text-[10px] text-emerald-300 cursor-pointer"
                      >
                        Enable
                      </button>
                      <button
                        type="button"
                        onClick={() => handleTogglePreference(channel, "*", false)}
                        className="rounded border border-[#26262C] bg-[#09090B] px-2 py-0.5 text-[10px] text-zinc-400 cursor-pointer"
                      >
                        Mute
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}

            {tab === "webhooks" && (
              <div className="space-y-3 text-xs">
                <form onSubmit={handleCreateWebhook} className="space-y-2 rounded border border-[#1C1C21] bg-[#141418] p-2.5">
                  <Input
                    type="url"
                    placeholder="https://hooks.example.com/forgeai"
                    value={newWebhookUrl}
                    onChange={(e) => setNewWebhookUrl(e.target.value)}
                    required
                  />
                  <div className="flex gap-2">
                    <Input
                      type="text"
                      placeholder="HMAC secret (optional)"
                      value={newWebhookSecret}
                      onChange={(e) => setNewWebhookSecret(e.target.value)}
                    />
                    <Button type="submit" size="sm" className="h-8 px-2.5 text-xs shrink-0 gap-1">
                      <Plus className="h-3 w-3" /> Add
                    </Button>
                  </div>
                </form>

                {webhooks.map((wh) => (
                  <div
                    key={wh.id}
                    className="flex items-center justify-between gap-2 rounded border border-[#1C1C21] bg-[#141418] px-2.5 py-2"
                  >
                    <div className="min-w-0">
                      <div className="truncate font-mono text-[11px] text-zinc-200">{wh.url}</div>
                      <div className="text-[10px] text-zinc-500">HMAC-SHA256 · {wh.active ? "Active" : "Paused"}</div>
                    </div>
                    <button
                      type="button"
                      onClick={() => handleDeleteWebhook(wh.id)}
                      className="rounded p-1 text-zinc-500 hover:text-rose-400 cursor-pointer"
                      aria-label="Delete webhook"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </div>
  );
};
