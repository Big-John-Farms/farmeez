// Route-level code splitting: each page (and its heavy dependencies such as
// chart.js, leaflet or qr-scanner) is fetched only when that route opens.
import { lazy } from "react";

export const LazyBoard = lazy(() => import("./pages/Board").then((m) => ({ default: m.Board })));
export const LazyLogin = lazy(() => import("./pages/Login").then((m) => ({ default: m.Login })));
export const LazyFirstRun = lazy(() => import("./pages/FirstRun").then((m) => ({ default: m.FirstRun })));
export const LazyConflicts = lazy(() => import("./pages/Conflicts").then((m) => ({ default: m.Conflicts })));
export const LazyScan = lazy(() => import("./pages/Scan").then((m) => ({ default: m.Scan })));
export const LazySensors = lazy(() => import("./pages/Sensors").then((m) => ({ default: m.Sensors })));
export const LazySettings = lazy(() => import("./pages/Settings").then((m) => ({ default: m.SettingsPage })));
export const LazyTasks = lazy(() => import("./pages/Tasks").then((m) => ({ default: m.Tasks })));
export const LazyWorkSheet = lazy(() => import("./pages/WorkSheet").then((m) => ({ default: m.WorkSheet })));
export const LazyCropPlan = lazy(() => import("./pages/CropPlan").then((m) => ({ default: m.CropPlanPage })));
export const LazyOverview = lazy(() => import("./pages/Overview").then((m) => ({ default: m.Overview })));
export const LazyMoney = lazy(() => import("./pages/Money").then((m) => ({ default: m.MoneyPage })));
export const LazyPeople = lazy(() => import("./pages/People").then((m) => ({ default: m.PeoplePage })));
export const LazyLogs = lazy(() => import("./pages/Logs").then((m) => ({ default: m.Logs })));
export const LazyMap = lazy(() => import("./pages/Map").then((m) => ({ default: m.FarmMap })));
export const LazyCalendar = lazy(() => import("./pages/Calendar").then((m) => ({ default: m.Calendar })));
export const LazyItems = lazy(() => import("./pages/Items").then((m) => ({ default: m.Items })));
export const LazyCodeRedirect = lazy(() => import("./pages/Items").then((m) => ({ default: m.CodeRedirect })));
export const LazyItemNew = lazy(() => import("./pages/Items").then((m) => ({ default: m.ItemNew })));
export const LazyItemDetail = lazy(() => import("./pages/ItemDetail").then((m) => ({ default: m.ItemDetail })));
export const LazyHolds = lazy(() => import("./pages/Holds").then((m) => ({ default: m.HoldsPage })));
export const LazyStock = lazy(() => import("./pages/Stock").then((m) => ({ default: m.StockPage })));
export const LazySales = lazy(() => import("./pages/Sales").then((m) => ({ default: m.SalesPage })));
export const LazyHelp = lazy(() => import("./pages/Help").then((m) => ({ default: m.HelpPage })));
