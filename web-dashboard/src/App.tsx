import { ShieldAlert, ShieldCheck } from 'lucide-react';
import { BrowserRouter, Navigate, Route, Routes } from 'react-router-dom';
import { DashboardLayout } from './components/DashboardLayout';
import { ProtectedRoute, PublicOnlyRoute } from './components/ProtectedRoute';
import { AuthProvider } from './contexts/AuthContext';
import { ThemeProvider } from './contexts/ThemeContext';
import { ApplicationsPage } from './pages/ApplicationsPage';
import { DashboardPage } from './pages/DashboardPage';
import { DevicesPage } from './pages/DevicesPage';
import { LoginPage } from './pages/LoginPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
import { RegisterPage } from './pages/RegisterPage';
import { UsageStatisticsPage } from './pages/UsageStatisticsPage';

export function App() {
  return (
    <ThemeProvider>
      <AuthProvider>
        <BrowserRouter>
          <Routes>
            <Route element={<PublicOnlyRoute />}>
              <Route path="/login" element={<LoginPage />} />
              <Route path="/register" element={<RegisterPage />} />
            </Route>

            <Route element={<ProtectedRoute />}>
              <Route element={<DashboardLayout />}>
                <Route path="/" element={<DashboardPage />} />
                <Route path="/devices" element={<DevicesPage />} />
                <Route path="/applications" element={<ApplicationsPage />} />
                <Route path="/usage" element={<UsageStatisticsPage />} />
                <Route
                  path="/policies"
                  element={
                    <PlaceholderPage
                      title="Chính sách"
                      moduleName="Policies"
                      description="Chức năng thiết lập giới hạn thời gian và hạn chế ứng dụng từ xa đang được phát triển và sẽ được bổ sung ở phiên bản tiếp theo."
                      icon={ShieldCheck}
                    />
                  }
                />
                <Route
                  path="/violations"
                  element={
                    <PlaceholderPage
                      title="Vi phạm"
                      moduleName="Violations"
                      description="Chức năng theo dõi nhật ký vi phạm chính sách sử dụng trên Android TV đang được phát triển và sẽ được bổ sung ở phiên bản tiếp theo."
                      icon={ShieldAlert}
                    />
                  }
                />
              </Route>
            </Route>

            <Route path="*" element={<Navigate to="/" replace />} />
          </Routes>
        </BrowserRouter>
      </AuthProvider>
    </ThemeProvider>
  );
}

export default App;
