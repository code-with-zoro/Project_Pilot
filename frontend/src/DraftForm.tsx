import { useLayoutEffect, useRef, type ComponentProps } from "react";
import { viewKey } from "./viewState";

// Only restore named, explicitly approved controls. Keep credentials and files
// out of storage even if the form grows new fields.
export function DraftForm({
  base,
  draft,
  fields,
  ...props
}: ComponentProps<"form"> & {
  base: string;
  draft: string;
  fields: string[];
}) {
  const ref = useRef<HTMLFormElement>(null);
  const key = viewKey(base, "form." + draft);
  useLayoutEffect(() => {
    const form = ref.current!;
    try {
      const saved = JSON.parse(sessionStorage.getItem(key) || "{}");
      for (const name of fields) {
        const field = form.elements.namedItem(name);
        if (
          (field instanceof HTMLInputElement ||
            field instanceof HTMLTextAreaElement ||
            field instanceof HTMLSelectElement) &&
          !field.disabled &&
          !["password", "file", "hidden"].includes(field.type) &&
          typeof saved[name] === "string"
        )
          field.value = saved[name];
      }
    } catch {
      sessionStorage.removeItem(key);
    }
  }, [key]);
  return (
    <form
      {...props}
      ref={ref}
      onReset={() => sessionStorage.removeItem(key)}
      onChange={(e) => {
        const item = e.target;
        if (
          !(
            item instanceof HTMLInputElement ||
            item instanceof HTMLTextAreaElement ||
            item instanceof HTMLSelectElement
          ) ||
          !fields.includes(item.name) ||
          ["password", "file", "hidden"].includes(item.type)
        )
          return;
        try {
          const saved = JSON.parse(sessionStorage.getItem(key) || "{}");
          saved[item.name] = item.value;
          sessionStorage.setItem(key, JSON.stringify(saved));
        } catch {
          sessionStorage.removeItem(key);
        }
      }}
    />
  );
}
