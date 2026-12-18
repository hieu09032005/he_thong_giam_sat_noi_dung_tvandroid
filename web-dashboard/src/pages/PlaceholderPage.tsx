import { Construction, type LucideIcon } from 'lucide-react';
import { Link } from 'react-router-dom';

interface PlaceholderPageProps {
  title: string;
  moduleName: string;
  description: string;
  icon: LucideIcon;
}

export function PlaceholderPage({
  title,
  moduleName,
  description,
  icon: Icon,
}: PlaceholderPageProps) {
  return (
    <div className="flex min-h-[60vh] items-center justify-center">
      <div className="w-full max-w-lg rounded-2xl border border-dashed border-slate-300 bg-white p-8 text-center shadow-xs dark:border-slate-700 dark:bg-slate-900">
        <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-indigo-50 text-indigo-600 dark:bg-indigo-950/60 dark:text-indigo-400">
          <Icon className="h-7 w-7" />
        </div>

        <div className="mt-4 inline-flex items-center gap-1.5 rounded-full bg-amber-50 px-3 py-1 text-xs font-semibold text-amber-700 dark:bg-amber-950/60 dark:text-amber-300">
          <Construction className="h-3.5 w-3.5" />
          Đang phát triển
        </div>

        <h2 className="mt-3 text-xl font-bold text-slate-900 dark:text-white">
          {title} ({moduleName})
        </h2>
        <p className="mt-2 text-sm leading-relaxed text-slate-600 dark:text-slate-400">
          {description}
        </p>

        <div className="mt-6">
          <Link
            to="/devices"
            className="inline-flex items-center justify-center rounded-lg border border-slate-200 bg-white px-4 py-2 text-sm font-medium text-slate-700 transition hover:bg-slate-50 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200 dark:hover:bg-slate-700"
          >
            Quay lại Quản lý thiết bị
          </Link>
        </div>
      </div>
    </div>
  );
}
