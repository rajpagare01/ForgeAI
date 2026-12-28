import { NextRequest, NextResponse } from "next/server";

export const REFRESH_COOKIE_NAME = "forgeai_refresh_token";
const SEVEN_DAYS_SECONDS = 60 * 60 * 24 * 7;

export function resolveGatewayUrl(): string {
  const raw =
    process.env.GATEWAY_URL ||
    process.env.API_GATEWAY_URL ||
    process.env.NEXT_PUBLIC_GATEWAY_URL ||
    "http://localhost:8080";
  return raw.replace(/\/+$/, "");
}

export function attachRefreshCookie(response: NextResponse, refreshToken: string): void {
  response.cookies.set({
    name: REFRESH_COOKIE_NAME,
    value: refreshToken,
    httpOnly: true,
    secure: process.env.COOKIE_SECURE === "false" ? false : process.env.NODE_ENV === "production",
    sameSite: "strict",
    path: "/",
    maxAge: SEVEN_DAYS_SECONDS,
  });
}

export function clearRefreshCookie(response: NextResponse): void {
  response.cookies.set({
    name: REFRESH_COOKIE_NAME,
    value: "",
    httpOnly: true,
    secure: process.env.COOKIE_SECURE === "false" ? false : process.env.NODE_ENV === "production",
    sameSite: "strict",
    path: "/",
    maxAge: 0,
  });
}

export function stripRefreshToken<T extends Record<string, unknown>>(payload: T): Omit<T, "refreshToken"> {
  if (!payload || typeof payload !== "object") {
    return payload;
  }
  const rest = { ...payload } as Record<string, unknown>;
  delete rest.refreshToken;
  if (rest.tokens && typeof rest.tokens === "object" && !Array.isArray(rest.tokens)) {
    const safeTokens = { ...(rest.tokens as Record<string, unknown>) };
    delete safeTokens.refreshToken;
    rest.tokens = safeTokens;
  }
  return rest as Omit<T, "refreshToken">;
}

export function buildForwardedHeaders(req: NextRequest): Record<string, string> {
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
  };
  const ua = req.headers.get("user-agent");
  if (ua) headers["User-Agent"] = ua;
  const xff = req.headers.get("x-forwarded-for");
  if (xff) headers["X-Forwarded-For"] = xff;
  return headers;
}
