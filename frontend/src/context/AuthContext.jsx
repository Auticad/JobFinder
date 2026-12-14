import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { authApi } from '../api/client.js';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);

  // Al caricamento chiede al server chi è l'utente: il cookie di sessione (non leggibile da JavaScript) decide
  useEffect(() => {
    authApi
      .me()
      .then(setUser)
      .catch(() => setUser(null))
      .finally(() => setLoading(false));
  }, []);

  // Il server imposta i cookie di sessione: qui non si conserva nessun token
  const login = useCallback(async (username, password) => {
    const res = await authApi.login(username, password);
    setUser(res.user);
    return res.user;
  }, []);

  /** Dopo un cambio password il server apre una nuova sessione (le vecchie non valgono più). */
  const startSession = useCallback((res) => {
    setUser(res.user);
  }, []);

  const logout = useCallback(async () => {
    try {
      await authApi.logout();
    } catch {
      // senza risposta del server l'utente esce comunque dall'interfaccia
    }
    setUser(null);
  }, []);

  return (
    <AuthContext.Provider value={{ user, loading, login, logout, startSession, setUser }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth deve essere usato dentro AuthProvider');
  return ctx;
}
