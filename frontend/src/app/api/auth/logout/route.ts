import { NextRequest, NextResponse } from "next/server";
import {
  buildForwardedHeaders,
  clearRefreshCookie,
  REFRESH_COOKIE_NAME,
  resolveGatewayUrl,
} from "@/lib/bff-auth";

export async function POST(req: NextRequest) {
  const refreshToken = req.cookies.get(REFRESH_COOKIE_NAME)?.value;
  const authHeader = req.headers.get("authorization");

  if (refreshToken || authHeader) {
    try {
      const headers = buildForwardedHeaders(req);
      if (authHeader) {
        headers["Authorization"] = authHeader;
      }
      await fetch(`${resolveGatewayUrl()}/api/v1/auth/logout`, {
        method: "POST",
        headers,
        body: JSON.stringify(refreshToken ? { refreshToken } : {}),
        cache: "no-store",
      });
    } catch {
      // Best-effort upstream revoke; always clear browser HttpOnly cookie
    }
  }

  const res = NextResponse.json({ loggedOut: true }, { status: 200 });
  clearRefreshCookie(res);
  return res;
}
