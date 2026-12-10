import { Navigate, useLocation } from 'react-router-dom';
import { useAuth } from '../context/AuthContext.jsx';

export default function ProtectedRoute({ children }) {
  const { user, loading } = useAuth();
  const location = useLocation();

  if (loading) return <div className="page-center">Caricamento…</div>;
  if (!user) return <Navigate to="/login" replace state={{ from: location }} />;
  // Password temporanea: prima di tutto va scelta una password personale
  if (user.mustChangePassword) return <Navigate to="/change-password" replace />;
  return children;
}
