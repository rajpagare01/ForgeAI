export type GatewayHealthListener = (online: boolean) => void;

const listeners = new Set<GatewayHealthListener>();
let lastKnownOnline: boolean | null = null;
let inflightProbe: Promise<boolean> | null = null;
let pollTimer: ReturnType<typeof setInterval> | null = null;
let lastProbeAt = 0;

const MIN_PROBE_INTERVAL_MS = 10_000;
const POLL_INTERVAL_MS = 20_000;

export async function probeGatewayHealthShared(
  gatewayBase: string,
  options: { force?: boolean; fetcher?: typeof fetch } = {}
): Promise<boolean> {
  const now = Date.now();
  if (!options.force && lastKnownOnline !== null && now - lastProbeAt < MIN_PROBE_INTERVAL_MS) {
    return lastKnownOnline;
  }
  if (inflightProbe) {
    return inflightProbe;
  }

  const fetchImpl = options.fetcher || fetch;
  inflightProbe = (async () => {
    let ok = false;
    try {
      const res = await fetchImpl(`${gatewayBase}/actuator/health`, { cache: "no-store" });
      ok = Boolean(res && res.ok);
    } catch {
      ok = false;
    }
    lastKnownOnline = ok;
    lastProbeAt = Date.now();
    for (const listener of listeners) {
      listener(ok);
    }
    return ok;
  })().finally(() => {
    inflightProbe = null;
  });

  return inflightProbe;
}

export function subscribeGatewayHealth(
  gatewayBase: string,
  listener: GatewayHealthListener
): () => void {
  listeners.add(listener);
  if (lastKnownOnline !== null) {
    listener(lastKnownOnline);
  }
  void probeGatewayHealthShared(gatewayBase);

  if (!pollTimer && typeof window !== "undefined") {
    pollTimer = setInterval(() => {
      if (listeners.size > 0) {
        void probeGatewayHealthShared(gatewayBase, { force: true });
      }
    }, POLL_INTERVAL_MS);
  }

  return () => {
    listeners.delete(listener);
    if (listeners.size === 0 && pollTimer) {
      clearInterval(pollTimer);
      pollTimer = null;
    }
  };
}

export function resetGatewayHealthSharedForTest(): void {
  listeners.clear();
  lastKnownOnline = null;
  inflightProbe = null;
  lastProbeAt = 0;
  if (pollTimer) {
    clearInterval(pollTimer);
    pollTimer = null;
  }
}
