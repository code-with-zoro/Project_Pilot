import { useLayoutEffect, useState } from "react";

const prefix = "pilot.view.v1:";
export function viewKey(scope: string, key: string) {
  return prefix + scope + ":" + key;
}
export function clearViews(scope?: string, group = "") {
  const start = scope === undefined ? prefix : viewKey(scope, group);
  for (const key of Object.keys(sessionStorage)) {
    if (key.startsWith(start)) sessionStorage.removeItem(key);
  }
}

// Project changes remount the workspace. Keep only explicitly opted-in UI
// values here, never API responses, provider credentials or authentication data.
export function useView<T>(scope: string, name: string, initial: T) {
  const key = viewKey(scope, name);
  const [value, set] = useState<T>(() => {
    try {
      const raw = sessionStorage.getItem(key);
      if (raw !== null) {
        const saved = JSON.parse(raw);
        if (
          saved != null &&
          typeof saved === typeof initial &&
          Array.isArray(saved) === Array.isArray(initial)
        )
          return saved;
      }
    } catch {}
    return initial;
  });
  useLayoutEffect(() => {
    try {
      sessionStorage.setItem(key, JSON.stringify(value));
    } catch {
      sessionStorage.removeItem(key);
    }
  }, [key, value]);
  return [value, set] as const;
}
