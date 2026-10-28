export interface Identity {
  uid: string;
  phone?: string;
}

export interface AuthVerifier {
  /** Returns the identity for a bearer token, or null if invalid. */
  verify(token: string): Promise<Identity | null>;
}

export async function firebaseVerifier(projectId: string): Promise<AuthVerifier> {
  const { initializeApp, getApps } = await import('firebase-admin/app');
  const { getAuth } = await import('firebase-admin/auth');
  const app = getApps()[0] ?? initializeApp({ projectId });
  const auth = getAuth(app);
  return {
    async verify(token) {
      try {
        const t = await auth.verifyIdToken(token);
        return { uid: t.uid, phone: t.phone_number };
      } catch {
        return null;
      }
    },
  };
}

/** Development only: "Bearer dev:<uid>" signs in as <uid>. Refused in production by loadConfig. */
export const devVerifier: AuthVerifier = {
  async verify(token) {
    const m = /^dev:([A-Za-z0-9_-]{1,64})$/.exec(token);
    return m ? { uid: m[1]! } : null;
  },
};
