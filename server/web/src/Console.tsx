// Signed-in console shell and routes. Loaded after sign-in so sign-in and the
// TV board do not fetch the console pages.
import { Suspense } from "react";
import { Navigate, Route, Routes } from "react-router";
import { extRoutes } from "./lib/extensions";
import { useUser } from "./lib/app";
import {
  LazyCalendar,
  LazyCodeRedirect,
  LazyConflicts,
  LazyCropPlan,
  LazyHelp,
  LazyHolds,
  LazyPleaseCheck,
  LazyItemDetail,
  LazyItemNew,
  LazyItems,
  LazyLogs,
  LazyMap,
  LazyMoney,
  LazyOverview,
  LazyPeople,
  LazyScan,
  LazySensors,
  LazySales,
  LazySettings,
  LazyStock,
  LazyTasks,
  LazyWorkSheet,
} from "./lazyPages";
import { Shell } from "./ui/Shell";

export function Console({
  capabilities,
  farmName,
  largeText,
  onToggleLargeText,
}: {
  capabilities: string[];
  farmName: string;
  largeText: boolean;
  onToggleLargeText: () => void;
}) {
  const { user } = useUser();
  const added = extRoutes(capabilities, user?.role === "owner");
  return (
    <Shell
      capabilities={capabilities}
      farmName={farmName}
      largeText={largeText}
      onToggleLargeText={onToggleLargeText}
    >
      <Suspense fallback={<div className="loading">…</div>}>
        <Routes>
          <Route path="/" element={<LazyOverview />} />
          <Route path="/scan" element={<LazyScan />} />
          <Route path="/i/:code" element={<LazyCodeRedirect />} />
          <Route path="/items" element={<LazyItems />} />
          <Route path="/animals" element={<LazyItems key="animals" kind="animals" />} />
          <Route path="/crops" element={<LazyItems key="crops" kind="crops" />} />
          <Route path="/places" element={<LazyItems key="places" kind="places" />} />
          <Route path="/items/new" element={<LazyItemNew />} />
          <Route path="/items/:id/edit" element={<LazyItemNew />} />
          <Route path="/items/:id" element={<LazyItemDetail />} />
          <Route path="/map" element={<LazyMap />} />
          <Route path="/calendar" element={<LazyCalendar />} />
          <Route path="/logs" element={<LazyLogs />} />
          <Route path="/tasks" element={<LazyTasks />} />
          <Route path="/tasks/day-sheet" element={<LazyWorkSheet />} />
          <Route path="/crop-plan" element={<LazyCropPlan />} />
          <Route path="/sensors" element={<LazySensors />} />
          <Route path="/phones" element={<Navigate to="/people" replace />} />
          <Route path="/settings" element={<LazySettings />} />
          <Route path="/conflicts" element={<LazyConflicts />} />
          <Route path="/holds" element={<LazyHolds />} />
          <Route path="/please-check" element={<LazyPleaseCheck />} />
          <Route path="/stock" element={<LazyStock />} />
          <Route path="/sales" element={<LazySales />} />
          <Route path="/money" element={<LazyMoney />} />
          <Route path="/help" element={<LazyHelp />} />
          <Route path="/help/:job" element={<LazyHelp />} />
          {!added.some((r) => r.path === "/people") && <Route path="/people" element={<LazyPeople />} />}
          {added.map((r) => (
            <Route key={r.path} path={r.path} element={r.element} />
          ))}
          <Route path="/login" element={<Navigate to="/" replace />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </Suspense>
    </Shell>
  );
}
