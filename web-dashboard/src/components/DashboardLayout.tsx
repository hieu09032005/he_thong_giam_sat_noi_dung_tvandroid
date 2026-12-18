import { useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import { Header } from './Header';
import { Sidebar } from './Sidebar';

const ROUTE_TITLES: Record<string, string> = {
  '/': 'Dashboard',
  '/devices': 'Quản lý thiết bị',
  '/applications': 'Ứng dụng',
  '/usage': 'Thống kê sử dụng',
  '/policies': 'Chính sách',
  '/violations': 'Vi phạm',
};

export function DashboardLayout() {
  const [mobileOpen, setMobileOpen] = useState(false);
  const location = useLocation();
  const title = ROUTE_TITLES[location.pathname] ?? 'TVMonitoring';

  return (
    <div className="min-h-screen bg-slate-50 text-slate-900 dark:bg-slate-950 dark:text-slate-100">
      <Sidebar mobileOpen={mobileOpen} onCloseMobile={() => setMobileOpen(false)} />
      <div className="flex min-h-screen flex-col lg:pl-64">
        <Header title={title} onOpenMobileMenu={() => setMobileOpen(true)} />
        <main className="mx-auto w-full max-w-7xl flex-1 p-4 sm:p-6">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
