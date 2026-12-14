import { Navigate, Route, Routes } from 'react-router-dom';
import LoginPage from './pages/LoginPage.jsx';
import AdsPage from './pages/AdsPage.jsx';
import AdDetailPage from './pages/AdDetailPage.jsx';
import RobotsPage from './pages/RobotsPage.jsx';
import RobotFormPage from './pages/RobotFormPage.jsx';
import RobotActivityPage from './pages/RobotActivityPage.jsx';
import ProtectedRoute from './components/ProtectedRoute.jsx';
import AppLayout from './components/AppLayout.jsx';
import SettingsPage from './pages/SettingsPage.jsx';
import ApplicationsPage from './pages/ApplicationsPage.jsx';
import NotificationsPage from './pages/NotificationsPage.jsx';
import DashboardPage from './pages/DashboardPage.jsx';
import ChangePasswordPage from './pages/ChangePasswordPage.jsx';
import ForgotPasswordPage from './pages/ForgotPasswordPage.jsx';
import ResetPasswordPage from './pages/ResetPasswordPage.jsx';
import ProfilePage from './pages/ProfilePage.jsx';
import CandidatePage from './pages/CandidatePage.jsx';
import EvaluationsPage from './pages/EvaluationsPage.jsx';
import RankingPage from './pages/RankingPage.jsx';
import CvVersionsPage from './pages/CvVersionsPage.jsx';
import LettersPage from './pages/LettersPage.jsx';
import SimulationPage from './pages/SimulationPage.jsx';
import TrainingPage from './pages/TrainingPage.jsx';
import PrintQuestionsPage from './pages/PrintQuestionsPage.jsx';
import AdminUsersPage from './pages/AdminUsersPage.jsx';
import AdminRunsPage from './pages/AdminRunsPage.jsx';
import { useAuth } from './context/AuthContext.jsx';

function AdminOnly({ children }) {
  const { user } = useAuth();
  return user?.role === 'ADMIN' ? children : <Navigate to="/" replace />;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route path="/reset-password" element={<ResetPasswordPage />} />
      <Route path="/change-password" element={<ChangePasswordPage />} />
      <Route path="/training/print" element={<ProtectedRoute><PrintQuestionsPage /></ProtectedRoute>} />
      <Route
        element={
          <ProtectedRoute>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/" element={<AdsPage />} />
        <Route path="/ads/:id" element={<AdDetailPage />} />
        <Route path="/robots" element={<RobotsPage />} />
        <Route path="/robots/new" element={<RobotFormPage />} />
        <Route path="/robots/:id" element={<RobotFormPage />} />
        <Route path="/robots/:id/activity" element={<RobotActivityPage />} />
        <Route path="/applications" element={<ApplicationsPage />} />
        <Route path="/notifications" element={<NotificationsPage />} />
        <Route path="/dashboard" element={<DashboardPage />} />
        <Route path="/profile" element={<ProfilePage />} />
        <Route path="/candidate" element={<CandidatePage />} />
        <Route path="/cv-versions" element={<CvVersionsPage />} />
        <Route path="/letters" element={<LettersPage />} />
        <Route path="/training" element={<TrainingPage />} />
        <Route path="/simulation" element={<SimulationPage />} />
        <Route path="/evaluations" element={<EvaluationsPage />} />
        <Route path="/ranking" element={<RankingPage />} />
        <Route path="/settings" element={<AdminOnly><SettingsPage /></AdminOnly>} />
        <Route path="/admin/users" element={<AdminOnly><AdminUsersPage /></AdminOnly>} />
        <Route path="/admin/runs" element={<AdminOnly><AdminRunsPage /></AdminOnly>} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
