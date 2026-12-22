import { useMemo, useEffect, useState } from "react";
import {
  ReactFlow,
  Background,
  Controls,
  MarkerType,
  Position,
  type ReactFlowInstance,
  type Node,
  type Edge,
} from "@xyflow/react";
import { useData, type Row } from "./api";
import { useView } from "./viewState";

export function network(files: Row[], links: Row[]) {
  const map = new Map<string, Row>(),
    paths = new Map<string, string>();
  const neighbors = new Map<string, Set<string>>();
  const edges: Edge[] = [];
  function add(file: Row) {
    map.set(file.id, file);
    neighbors.set(file.id, new Set());
  }
  for (const file of files) {
    paths.set(file.integrationId + "/" + file.path, file.id);
    if (!file.deleted) add(file);
  }
  for (const link of links) {
    const target = map.get(link.dependency);
    if (!target) continue;
    const path = target.integrationId + "/" + link.callerPath;
    const known = paths.get(path);
    if (known && !map.has(known)) continue;
    const source = known || "missing-" + map.size;
    if (!known) {
      paths.set(path, source);
      add({
        id: source,
        path: link.callerPath,
        missing: true,
        integrationId: target.integrationId,
      });
    }
    neighbors.get(source)!.add(target.id);
    neighbors.get(target.id)!.add(source);
    edges.push({
      id: "link-" + edges.length,
      source,
      target: target.id,
      data: { count: link.occurrences },
    });
  }
  // Start each connected component at a hub. Place successive rings in columns.
  const ids = [...map.keys()].sort(
    (a, b) => neighbors.get(b)!.size - neighbors.get(a)!.size,
  );
  const seen = new Set<string>(),
    nodes: Node[] = [];
  let x = 0,
    y = 0,
    height = 0;
  const wrap = Math.max(4, Math.ceil(Math.sqrt(ids.length) * 0.85));
  for (const root of ids) {
    if (seen.has(root)) continue;
    seen.add(root);
    const layers: string[][] = [[root]];
    for (const layer of layers) {
      const next: string[] = [];
      for (const id of layer)
        for (const peer of neighbors.get(id)!) {
          if (!seen.has(peer)) {
            seen.add(peer);
            next.push(peer);
          }
        }
      if (next.length) layers.push(next);
    }
    const columns = layers.flatMap((layer) => {
      const parts: string[][] = [];
      for (let i = 0; i < layer.length; i += wrap)
        parts.push(layer.slice(i, i + wrap));
      return parts;
    });
    const rows = Math.max(...columns.map((c) => c.length));
    if (x && x + columns.length > wrap) {
      x = 0;
      y += height + 0.55;
      height = 0;
    }
    columns.forEach((col, i) =>
      col.forEach((id, j) => {
        const file = map.get(id)!;
        const segments = file.path.split("/");
        const name = segments.pop();
        nodes.push({
          id,
          position: {
            x: (x + i) * 245,
            y: (y + j + (rows - col.length) / 2) * 104,
          },
          sourcePosition: Position.Right,
          targetPosition: Position.Left,
          ariaLabel: file.path,
          data: {
            label: (
              <div title={file.path}>
                <b>{name}</b>
                <small>
                  {file.missing
                    ? "Not synced"
                    : segments.join("/") || "Project root"}
                </small>
              </div>
            ),
          },
          className: file.missing
            ? "unavailable"
            : neighbors.get(id)!.size
              ? "connected"
              : "isolated",
        });
      }),
    );
    x += columns.length + (neighbors.get(root)!.size ? 0.3 : 0);
    height = Math.max(height, rows);
  }
  return { map, neighbors, nodes, edges };
}
const empty: Row[] = [];
export default function FileGraph({
  base,
  files,
  open,
}: {
  base: string;
  files: Row[];
  open: (id: string) => void;
}) {
  const links = useData(base + "/file-links", 30000);
  const graph = useMemo(
    () => network(files, links.data || empty),
    [files, links.data],
  );
  const [chosen, pick] = useView(base, "Graph.selection", "");
  const [query, search] = useView(base, "Graph.search", "");
  const [local, focus] = useView(base, "Graph.local", false);
  const [flow, setFlow] = useState<ReactFlowInstance | null>(null);
  const file = graph.map.get(chosen);
  const peers = graph.neighbors.get(chosen);
  const matches = (id: string) =>
    graph.map.get(id)!.path.toLowerCase().includes(query.trim().toLowerCase());
  const visible = (id: string) =>
    !file || !local || id === chosen || peers?.has(id);
  const nodes = graph.nodes
    .filter((n) => visible(n.id))
    .map((n) => ({
      ...n,
      selected: n.id === chosen,
      style: { opacity: matches(n.id) ? 1 : 0.23 },
    }));
  const edges = graph.edges
    .filter((e) => visible(e.source) && visible(e.target))
    .map((e) => {
      const active = e.source === chosen || e.target === chosen;
      const color = active ? "#9172ff" : "#8292b2";
      return {
        ...e,
        style: {
          stroke: color,
          strokeWidth: active ? 2.6 : 1.6,
          opacity: file && !active ? 0.24 : 1,
        },
        markerEnd: {
          type: MarkerType.ArrowClosed,
          color,
          width: 18,
          height: 18,
        },
      };
    });
  useEffect(() => {
    if (!flow) return;
    const timer = setTimeout(() => {
      void flow.fitView({ padding: 0.18, maxZoom: 1.15 });
    }, 100);
    return () => clearTimeout(timer);
  }, [flow, graph, local, local ? chosen : ""]);
  const results = query.trim() ? nodes.filter((n) => matches(n.id)) : [];
  function select(id: string) {
    pick(id);
    search("");
    const node = graph.nodes.find((n) => n.id === id);
    if (node && !local)
      void flow?.setCenter(node.position.x + 90, node.position.y + 30, {
        zoom: 1,
        duration: 240,
      });
  }
  if (links.isLoading) return <p className="pad">Mapping dependencies...</p>;
  if (links.error)
    return <button onClick={() => links.refetch()}>Retry loading graph</button>;
  if (!nodes.length)
    return (
      <p className="pad">Sync files from VS Code to see their connections.</p>
    );
  return (
    <div className="fileGraph column fill">
      <div className="graphBar">
        <div className="row wrap">
          <input
            aria-label="Find graph file"
            type="search"
            placeholder="Find a file..."
            value={query}
            onChange={(e) => search(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter" && results.length) select(results[0].id);
            }}
          />
          <button
            disabled={!file}
            aria-pressed={local && !!file}
            onClick={() => focus(!local)}
          >
            One hop
          </button>
          <button
            onClick={() => {
              focus(false);
              pick("");
              search("");
              void flow?.fitView({ padding: 0.18, maxZoom: 1.15 });
            }}
          >
            Overview
          </button>
        </div>
        <small>
          {nodes.length} files · {edges.length} links · Caller → dependency
        </small>
        {query.trim() && (
          <div className="graphResults">
            {results.length
              ? results.slice(0, 30).map((n) => (
                  <button key={n.id} onClick={() => select(n.id)}>
                    {graph.map.get(n.id)!.path}
                  </button>
                ))
              : "No matching files"}
          </div>
        )}
      </div>
      <div className="fill graphCanvas">
        <ReactFlow
          nodes={nodes}
          edges={edges}
          onInit={setFlow}
          fitView
          minZoom={0.025}
          maxZoom={2}
          nodesDraggable={false}
          nodesConnectable={false}
          onNodeClick={(_, n) => pick(n.id)}
          onPaneClick={() => {
            pick("");
            focus(false);
          }}
          onNodeDoubleClick={(_, n) => {
            if (!graph.map.get(n.id)?.missing) open(n.id);
          }}
          zoomOnDoubleClick={false}
          onlyRenderVisibleElements
        >
          <Background gap={22} color="var(--border)" />
          <Controls showInteractive={false} />
        </ReactFlow>
      </div>
      {file ? (
        <div className="graphInspect">
          <div className="row wrap">
            <strong>{file.path}</strong>
            <button
              className="primary push"
              disabled={file.missing}
              onClick={() => open(chosen)}
            >
              {file.missing ? "Not synced" : "Open source"}
            </button>
          </div>
          {!peers?.size && <small>No reported links for this file.</small>}
          {edges
            .filter((e) => e.source === chosen || e.target === chosen)
            .map((e) => {
              const out = e.source === chosen,
                id = out ? e.target : e.source;
              return (
                <button key={e.id} onClick={() => select(id)}>
                  {out ? "Uses" : "Used by"} {graph.map.get(id)!.path} (
                  {String(e.data?.count)})
                </button>
              );
            })}
        </div>
      ) : (
        <small className="graphHint">
          {edges.length
            ? "Select a file to trace its links. Double-click to open source."
            : "No dependencies reported. Showing synced files."}
        </small>
      )}
    </div>
  );
}
