import { NextRequest, NextResponse } from "next/server";
import {
  attachRefreshCookie,
  buildForwardedHeaders,
  clearRefreshCookie,
  REFRESH_COOKIE_NAME,
  resolveGatewayUrl,
} from "@/lib/bff-auth";

export async function GET(req: NextRequest) {
  const refreshToken = req.cookies.get(REFRESH_COOKIE_NAME)?.value;
  if (!refreshToken) {
    return NextResponse.json({ authenticated: false, accessToken: null, user: null }, { status: 200 });
  }

  const gateway = resolveGatewayUrl();
  try {
    const refreshRes = await fetch(`${gateway}/api/v1/auth/refresh`, {
      method: "POST",
      headers: buildForwardedHeaders(req),
      body: JSON.stringify({ refreshToken }),
      cache: "no-store",
    });

    if (!refreshRes.ok) {
      const res = NextResponse.json({ authenticated: false, accessToken: null, user: null }, { status: 200 });
      if (refreshRes.status === 401 || refreshRes.status === 403) {
        clearRefreshCookie(res);
      }
      return res;
    }

    const tokens = await refreshRes.json().catch(() => ({}));
    const accessToken: string | null = typeof tokens?.accessToken === "string" ? tokens.accessToken : null;
    if (!accessToken) {
      return NextResponse.json({ authenticated: false, accessToken: null, user: null }, { status: 200 });
    }

    let user: unknown = null;
    try {
      const userRes = await fetch(`${gateway}/api/v1/users/me`, {
        headers: {
          ...buildForwardedHeaders(req),
          Authorization: `Bearer ${accessToken}`,
        },
        cache: "no-store",
      });
      if (userRes.ok) {
        user = await userRes.json();
      }
    } catch {
      // Non-fatal: client auth provider will retry or clear cleanly
    }

    const res = NextResponse.json(
      {
        authenticated: Boolean(user),
        accessToken,
        expiresIn: tokens?.expiresIn ?? 900,
        user,
      },
      { status: 200 }
    );
    if (typeof tokens?.refreshToken === "string" && tokens.refreshToken.length > 0) {
      attachRefreshCookie(res, tokens.refreshToken);
    }
    return res;
  } catch {
    return NextResponse.json({ authenticated: false, accessToken: null, user: null }, { status: 200 });
  }
}
