import { useLayoutEffect, useRef, useState } from "react";
import { PanelLeftClose, PanelLeftOpen, ChevronDown } from "lucide-react";
import { Link } from "react-router-dom";
import { useView } from "./viewState";
import text from "./guide.txt?raw";

const chapters = text
  .trim()
  .split(/^# /m)
  .slice(1)
  .map((section, i) => {
    const [name, ...parts] = section.split(/^## /m);
    return {
      name: name.trim(),
      topics: parts.map((part, j) => {
        const [title, ...lines] = part.trim().split(/\r?\n/);
        return { title, lines, id: i + "-" + j, search: part.toLowerCase() };
      }),
    };
  });

export default function Guide({ guest = false }: { guest?: boolean }) {
  const [hidden, hide] = useView("guide", "closed", false);
  const [expanded, expand] = useView<number[]>("guide", "chapters", [0]);
  const [query, set] = useView("guide", "search", "");
  const [active, mark] = useState("");
  const reading = useRef<HTMLDivElement>(null);
  const token = query.trim().toLowerCase();
  const key = "pilot.view.v1:guide:reading";
  const groups = chapters.map((c) => ({
    ...c,
    topics: c.topics.filter(
      (t) => t.search.includes(token) || c.name.toLowerCase().includes(token),
    ),
  }));
  const count = groups.reduce((n, c) => n + c.topics.length, 0);
  function track() {
    const el = reading.current!;
    const top = el.getBoundingClientRect().top;
    const headings = Array.from(el.querySelectorAll("h2"));
    const current =
      headings
        .filter((h) => h.getBoundingClientRect().top <= top + 78)
        .at(-1) || headings[0];
    mark(current?.id || "");
  }
  useLayoutEffect(() => {
    const el = reading.current!;
    el.scrollTop = Number(sessionStorage.getItem(key)) || 0;
    track();
    return () => {
      sessionStorage.setItem(key, String(el.scrollTop));
    };
  }, []);
  function search(value: string) {
    set(value);
    expand((prev) => prev.filter((i) => i >= 0));
    reading.current!.scrollTop = 0;
    mark("");
  }
  function jump(id: string) {
    const el = reading.current!,
      heading = document.getElementById(id)!;
    el.scrollTop +=
      heading.getBoundingClientRect().top - el.getBoundingClientRect().top - 48;
    heading.focus({ preventScroll: true });
    mark(id);
    if (window.innerWidth <= 760) hide(true);
  }
  function toggleIndex() {
    const el = reading.current!;
    const heading = document.getElementById(active);
    const offset = heading?.getBoundingClientRect().top;
    hide(!hidden);
    if (heading && offset !== undefined)
      requestAnimationFrame(() => {
        el.scrollTop += heading.getBoundingClientRect().top - offset;
      });
  }
  const label = hidden ? "Show index" : "Hide index";
  return (
    <div className="manual fill column">
      <div className="manualTop row">
        <button
          aria-expanded={!hidden}
          aria-controls="manual-index"
          title={label}
          aria-label={label}
          onClick={toggleIndex}
        >
          {hidden ? <PanelLeftOpen /> : <PanelLeftClose />}
          <span>{label}</span>
        </button>
        <h1>Documentation</h1>
        <input
          type="search"
          aria-label="Search documentation"
          placeholder="Search the guide..."
          value={query}
          onKeyDown={(e) => {
            if (e.key === "Enter" && count)
              jump(groups.flatMap((c) => c.topics)[0].id);
          }}
          onChange={(e) => search(e.target.value)}
        />
        {guest && <Link to="/">Sign in</Link>}
      </div>
      <div className="book fill">
        <div
          id="manual-index"
          role="navigation"
          aria-label="Guide index"
          hidden={hidden}
        >
          <small>{token ? count + " matching topics" : "On this page"}</small>
          {groups.map(({ name, topics }, i) => {
            if (!topics.length) return null;
            const open = token
              ? !expanded.includes(-i - 1)
              : expanded.includes(i);
            const k = token ? -i - 1 : i;
            return (
              <div key={name}>
                <button
                  className="chapter"
                  aria-expanded={open}
                  onClick={() =>
                    expand(
                      expanded.includes(k)
                        ? expanded.filter((n) => n !== k)
                        : [...expanded, k],
                    )
                  }
                >
                  <span>{String(i + 1).padStart(2, "0")}</span>
                  {name}
                  <ChevronDown className="push" />
                </button>
                {open &&
                  topics.map((t) => (
                    <button
                      key={t.id}
                      className="topic"
                      aria-current={active === t.id ? "location" : undefined}
                      onClick={() => jump(t.id)}
                    >
                      {t.title}
                    </button>
                  ))}
              </div>
            );
          })}
        </div>
        <div
          ref={reading}
          className="reading fill"
          role="region"
          aria-label="Guide content"
          tabIndex={0}
          onScroll={track}
        >
          <div className="pages">
            {token && (
              <div className="row">
                <strong>
                  {count ? count + " matching topics" : "No matching topics"}
                </strong>
                <button onClick={() => search("")}>Clear search</button>
              </div>
            )}
            {groups.map(
              ({ name, topics }, i) =>
                topics.length > 0 && (
                  <section key={name}>
                    <div className="chapterName">
                      {String(i + 1).padStart(2, "0")} / {name}
                    </div>
                    {topics.map(({ title, lines, id }) => (
                      <div key={id}>
                        <h2 id={id} tabIndex={-1}>
                          {title}
                        </h2>
                        {lines.map((line, n) => {
                          if (line.startsWith(">"))
                            return <pre key={n}>{line.slice(1)}</pre>;
                          const [label, body] = line.split(" | ");
                          return body ? (
                            <p
                              className={
                                label === "Tip" || label === "Warning"
                                  ? "callout"
                                  : ""
                              }
                              key={n}
                            >
                              <strong>{label}</strong> {body}
                            </p>
                          ) : (
                            <p key={n}>{line}</p>
                          );
                        })}
                      </div>
                    ))}
                  </section>
                ),
            )}
            {count > 0 && (
              <button
                onClick={() => jump(groups.flatMap((c) => c.topics)[0].id)}
              >
                Back to top
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
