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

    const tokens = (await refreshRes.json().catch(() => ({}))) as {
      accessToken?: string;
      refreshToken?: string;
      expiresIn?: number;
      tokens?: { accessToken?: string; refreshToken?: string; expiresIn?: number };
    };
    const accessToken =
      typeof tokens?.accessToken === "string"
        ? tokens.accessToken
        : typeof tokens?.tokens?.accessToken === "string"
          ? tokens.tokens.accessToken
          : null;
    const rotatedRefresh =
      typeof tokens?.refreshToken === "string"
        ? tokens.refreshToken
        : typeof tokens?.tokens?.refreshToken === "string"
          ? tokens.tokens.refreshToken
          : null;

    if (!accessToken) {
      return NextResponse.json({ authenticated: false, accessToken: null, user: null }, { status: 200 });
    }

    let user: unknown = null;
    let userFetchStatus: number | null = null;
    try {
      const userRes = await fetch(`${gateway}/api/v1/users/me`, {
        headers: {
          ...buildForwardedHeaders(req),
          Authorization: `Bearer ${accessToken}`,
        },
        cache: "no-store",
      });
      userFetchStatus = userRes.status;
      if (userRes.ok) {
        user = await userRes.json();
      }
    } catch (err) {
      console.warn("[Auth BFF] /users/me lookup failed during session hydration:", err);
    }

    const userRejected = userFetchStatus === 401 || userFetchStatus === 403;
    const res = NextResponse.json(
      {
        authenticated: Boolean(user) || (!userRejected && Boolean(accessToken)),
        accessToken: userRejected ? null : accessToken,
        expiresIn: tokens?.expiresIn ?? tokens?.tokens?.expiresIn ?? 900,
        user,
      },
      { status: 200 }
    );
    if (userRejected) {
      clearRefreshCookie(res);
    } else if (rotatedRefresh && rotatedRefresh.length > 0) {
      attachRefreshCookie(res, rotatedRefresh);
    }
    return res;
  } catch (err) {
    console.warn("[Auth BFF] session bootstrap unreachable:", err);
    return NextResponse.json({ authenticated: false, accessToken: null, user: null }, { status: 200 });
  }
}
