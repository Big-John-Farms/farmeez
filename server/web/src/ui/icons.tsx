// One icon set for the whole console: Lucide (ISC, license in public/licenses/lucide.txt).
// Only the icons listed here are bundled.
import {
  PawPrint, Bell, BookOpen, Box, Building2, CalendarDays, Camera, CircleAlert, ClipboardList, CloudSun, FileText, House, Layers,
  ListChecks, LogOut, MapPinned, Menu, Monitor, Plus, QrCode, Search, Settings, ShieldCheck, Smartphone, Sprout,
  Tractor, Type, Users, Wallet, Waves, X, Activity, Sun, Moon, Check, Volume2, type LucideIcon,
} from "lucide-react";

const ICONS = {
  home: House, work: ListChecks, calendar: CalendarDays, animal: PawPrint, plant: Sprout, map: MapPinned, stock: Box,
  sensor: Activity, money: Wallet, people: Users, report: FileText, settings: Settings, phone: Smartphone,
  tv: Monitor, search: Search, bell: Bell, plus: Plus, menu: Menu, close: X, text: Type, history: ClipboardList,
  audit: ShieldCheck, alert: CircleAlert, weather: CloudSun, scan: QrCode, camera: Camera, equipment: Tractor,
  structure: Building2, land: Layers, water: Waves, care: BookOpen, logout: LogOut, sun: Sun, moon: Moon, check: Check, sound: Volume2,
} satisfies Record<string, LucideIcon>;
export type IconName = keyof typeof ICONS;

export function Icon({ name, size = 20 }: { name: string; size?: number }) {
  const C = ICONS[name as IconName] ?? Layers;
  return <C size={size} strokeWidth={2} aria-hidden focusable={false} className="ic" />;
}

/** Icon for an item type; groups are animals. */
export const typeIcon = (type: string): IconName =>
  (({ group: "animal", inventory: "stock" }) as Record<string, IconName>)[type] ?? (type in ICONS ? (type as IconName) : "land");
