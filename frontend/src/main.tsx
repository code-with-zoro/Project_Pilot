import { clearViews, useView } from "./viewState";
import { useRef, useState, useEffect } from "react";
import { createRoot } from "react-dom/client";
import {
  useNavigate,
  useLocation,
  HashRouter,
  NavLink,
  Routes,
  Route,
} from "react-router-dom";
import {
  QueryClient,
  QueryClientProvider,
  useQuery,
} from "@tanstack/react-query";
import {
  Sun,
  Moon,
  Terminal,
  BookOpen,
  Database,
  Plug,
  LogOut,
  Plus,
  Settings2,
  ArrowRight,
  FolderGit2,
} from "lucide-react";
import { api, session, useAction, useData, useLive } from "./api";
import Workbench from "./Workbench";
import Guide from "./Guide";
import { Connections, Knowledge } from "./Settings";
import "./style.css";
const tabs = [
  ["", "Workbench", Terminal],
  ["connection", "Connection & Providers", Plug],
  ["knowledge", "Knowledge Base", Database],
  ["docs", "Documentation", BookOpen],
] as const;
function Brand() {
  return (
    <b className="brand">
      <img width="34" src="/pilot.svg" alt="" />
      Project Pilot
    </b>
  );
}
function System() {
  const [black, toggle] = useState(localStorage.theme === "black");
  useEffect(() => {
    document.documentElement.dataset.theme = localStorage.theme = black
      ? "black"
      : "white";
  }, [black]);
  const health = useQuery({
    queryKey: ["health"],
    queryFn: async () => {
      const r = await fetch("/actuator/health");
      return r.ok && (await r.json()).status === "UP";
    },
    refetchInterval: 30000,
  });
  return (
    <div className="row system">
      <span>
        <i className={health.data ? "ok" : ""} />
        Backend{" "}
        {health.isPending ? "checking" : health.data ? "online" : "offline"}
      </span>
      <button
        title={black ? "White mode" : "Black mode"}
        onClick={() => toggle(!black)}
      >
        {black ? <Sun /> : <Moon />}
      </button>
    </div>
  );
}
function Login() {
  const [reg, change] = useState(false),
    a = useAction();
  return (
    <main className="login">
      <section className="hero">
        <Brand />
        <div>
          <img src="/assets/art.svg" alt="" className="art" />
          <h1>Your code, in context.</h1>
          <p>
            Explore source, trace dependencies and review changes in one
            developer workbench.
          </p>
        </div>
        <small>PROJECT PILOT　 /　 DEVELOPER WORKBENCH</small>
      </section>
      <section className="entry">
        <System />
        <form
          className="stack"
          onSubmit={(e) => {
            e.preventDefault();
            const data = Object.fromEntries(new FormData(e.currentTarget));
            a.run(async () =>
              session(
                await api(
                  "/auth/" + (reg ? "register" : "login"),
                  "POST",
                  data,
                ),
                String(data.email),
              ),
            );
          }}
        >
          <Brand />
          <div>
            <h1>{reg ? "Create account" : "Welcome back"}</h1>
            <p>
              {reg
                ? "Set up your Project Pilot workspace."
                : "Sign in to your Project Pilot workspace."}
            </p>
          </div>
          <label>
            Email address
            <input
              type="email"
              name="email"
              placeholder="you@example.com"
              autoComplete="email"
              required
            />
          </label>
          <label>
            Password
            <input
              type="password"
              name="password"
              autoComplete={reg ? "new-password" : "current-password"}
              placeholder={
                reg ? "At least 12 characters" : "Enter your password"
              }
              minLength={12}
              maxLength={128}
              required
            />
          </label>
          <button className="primary" disabled={a.busy}>
            {reg ? "Create account" : "Sign in"}
            <ArrowRight />
          </button>
          {a.notice}
          <NavLink to="/docs">Read the setup guide</NavLink>
          <div className="center">
            {reg ? "Already registered?" : "New to Project Pilot?"}{" "}
            <button type="button" className="link" onClick={() => change(!reg)}>
              {reg ? "Sign in" : "Create account"}
            </button>
          </div>
        </form>
      </section>
    </main>
  );
}
function Workspace({ id }: { id: string }) {
  const base = id ? "/projects/" + id : "",
    live = useLive(base),
    links = useData(base && base + "/integrations", 20000);
  return (
    <>
      <div className="strip">
        <span>{id ? live : "No project"}</span>
        <span>
          Pp ·{" "}
          {links.data
            ?.map((l) => (l.revoked ? "REVOKED" : l.connectionStatus))
            .join(", ") || "Unpaired"}
        </span>
      </div>
      <Routes>
        <Route path="/docs" element={<Guide />} />
        {id && (
          <>
            <Route path="/connection" element={<Connections base={base} />} />
            <Route path="/knowledge" element={<Knowledge base={base} />} />
          </>
        )}
        <Route
          path="*"
          element={
            id ? (
              <Workbench base={base} />
            ) : (
              <div className="empty">
                <FolderGit2 size={44} />
                <h2>Start with a project</h2>
                <p>
                  Create a project above to connect VS Code and inspect changes.
                </p>
                <NavLink to="/docs">Read the setup guide →</NavLink>
              </div>
            )
          }
        />
      </Routes>
    </>
  );
}
function Shell() {
  const navigate = useNavigate(),
    location = useLocation();
  const canReturn = window.history.state?.idx > 0;
  const projects = useData("/projects"),
    [choice, pick] = useView("account", "main.choice", ""),
    a = useAction();
  const selected =
      projects.data?.find((p) => p.id === choice) ?? projects.data?.[0],
    id = selected?.id || "";
  const cache = useStateCache(id);
  const [action, show] = useState<"Create" | "Rename" | "Delete" | null>(null);
  const [name, type] = useState("");
  const dialog = useRef<HTMLDialogElement>(null);
  const removing = action === "Delete";
  function open(action: "Create" | "Rename" | "Delete") {
    type(action === "Rename" ? selected!.name : "");
    show(action);
    dialog.current?.showModal();
  }
  function submit() {
    a.run(async () => {
      if (removing) {
        if (!selected || name !== selected.name)
          throw Error("Enter the exact project name.");
        await api("/projects/" + id, "DELETE");
        clearViews("/projects/" + id);
        pick("");
      } else {
        const created = await api(
          action === "Create" ? "/projects" : "/projects/" + id,
          action === "Create" ? "POST" : "PATCH",
          { name: name.trim() },
        );
        pick(created.id);
      }
      await projects.refetch();
      dialog.current?.close();
    }, "");
  }
  return (
    <main className="app">
      <header>
        <Brand />
        <nav>
          {tabs.map(([path, title, Icon]) => (
            <NavLink end key={path} to={"/" + path}>
              <Icon />
              {title}
            </NavLink>
          ))}
        </nav>
        <System />
      </header>
      <div className="toolbar row">
        <button
          disabled={!canReturn && location.pathname === "/"}
          onClick={() => (canReturn ? navigate(-1) : navigate("/"))}
        >
          {" "}
          &larr; Back
        </button>
        <FolderGit2 />
        <select
          aria-label="Project"
          value={id}
          onChange={(e) => pick(e.target.value)}
        >
          {projects.data?.map((p) => (
            <option value={p.id} key={p.id}>
              {p.name}
            </option>
          ))}
        </select>
        <button onClick={() => open("Create")}>
          <Plus />
          New project
        </button>
        {id && (
          <details
            key={id}
            onBlur={(e) => {
              if (!e.currentTarget.contains(e.relatedTarget))
                e.currentTarget.open = false;
            }}
            onKeyDown={(e) => {
              if (e.key === "Escape") e.currentTarget.open = false;
            }}
            onClick={(e) => {
              if ((e.target as Element).closest("button"))
                e.currentTarget.open = false;
            }}
          >
            <summary title="Project settings">
              <Settings2 />
            </summary>
            <aside>
              <button onClick={() => open("Rename")}>Rename</button>
              <button onClick={() => open("Delete")}>Delete project</button>
            </aside>
          </details>
        )}
        {projects.error?.message}
        <dialog
          ref={dialog}
          className="project-modal"
          aria-labelledby="project-title"
          onCancel={(e) => {
            if (a.busy) e.preventDefault();
          }}
        >
          <form
            className="stack"
            onSubmit={(e) => {
              e.preventDefault();
              submit();
            }}
          >
            <h2 id="project-title">{action} project</h2>
            {removing ? (
              <p>
                This permanently deletes <strong>{selected?.name}</strong> and
                its data. Type the project name to confirm.
              </p>
            ) : (
              <p>
                {action === "Create"
                  ? "Choose a name for your new workspace."
                  : "Choose a new name for this project."}
              </p>
            )}
            <label>
              {removing ? "Confirm project name" : "Project name"}
              <input
                autoFocus
                required
                autoComplete="off"
                value={name}
                onChange={(e) => type(e.target.value)}
              />
            </label>
            {a.notice}
            <div className="row">
              <button
                type="button"
                className="push"
                disabled={a.busy}
                onClick={() => dialog.current?.close()}
              >
                Cancel
              </button>
              <button
                className={removing ? "danger" : "primary"}
                disabled={
                  a.busy ||
                  !name.trim() ||
                  (removing && name !== selected?.name)
                }
              >
                {action} project
              </button>
            </div>
          </form>
        </dialog>
        <span className="push">{sessionStorage.getItem("pilot.email")}</span>
        <button title="Sign out" onClick={() => session()}>
          <LogOut />
        </button>
      </div>
      <QueryClientProvider client={cache} key={id}>
        <Workspace id={id} />
      </QueryClientProvider>
    </main>
  );
}
function client() {
  return new QueryClient({
    defaultOptions: {
      queries: { retry: false, gcTime: 30000, refetchOnWindowFocus: false },
    },
  });
}
import { useMemo } from "react";
function useStateCache(key: string) {
  const c = useMemo(client, [key]);
  useEffect(() => () => c.clear(), [c]);
  return c;
}
function App() {
  const [num, set] = useState(0),
    cache = useStateCache(String(num));
  useEffect(() => {
    const change = () => set((n) => n + 1);
    window.addEventListener("session", change);
    return () => window.removeEventListener("session", change);
  }, []);
  return (
    <HashRouter>
      <QueryClientProvider key={num} client={cache}>
        {sessionStorage.getItem("pilot.refresh") ? (
          <Shell />
        ) : (
          <Routes>
            <Route
              path="/docs"
              element={
                <main className="app">
                  <Guide guest />
                </main>
              }
            />
            <Route path="*" element={<Login />} />
          </Routes>
        )}
      </QueryClientProvider>
    </HashRouter>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
