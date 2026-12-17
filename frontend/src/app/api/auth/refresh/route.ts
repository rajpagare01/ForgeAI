import { NextRequest, NextResponse } from "next/server";
import {
  attachRefreshCookie,
  buildForwardedHeaders,
  clearRefreshCookie,
  REFRESH_COOKIE_NAME,
  resolveGatewayUrl,
  stripRefreshToken,
} from "@/lib/bff-auth";

export async function POST(req: NextRequest) {
  const refreshToken = req.cookies.get(REFRESH_COOKIE_NAME)?.value;
  if (!refreshToken) {
    return NextResponse.json({ message: "No active refresh session cookie" }, { status: 401 });
  }

  try {
    const upstream = await fetch(`${resolveGatewayUrl()}/api/v1/auth/refresh`, {
      method: "POST",
      headers: buildForwardedHeaders(req),
      body: JSON.stringify({ refreshToken }),
      cache: "no-store",
    });

    const data = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const denied = NextResponse.json(data, { status: upstream.status });
      if (upstream.status === 401 || upstream.status === 403) {
        clearRefreshCookie(denied);
      }
      return denied;
    }

    const res = NextResponse.json(stripRefreshToken(data), { status: 200 });
    if (typeof data?.refreshToken === "string" && data.refreshToken.length > 0) {
      attachRefreshCookie(res, data.refreshToken);
    }
    return res;
  } catch (err: any) {
    return NextResponse.json(
      { error: "Auth BFF refresh failed", message: err?.message || "Gateway unreachable" },
      { status: 502 }
    );
  }
}
