import type { Row } from "./api";
export function tree(files: Row[]) {
  const root: Row = { children: new Map(), files: [], key: "" };
  for (const file of files) {
    let current = root;
    const parts = [file.integrationId, ...file.path.split("/").slice(0, -1)];
    for (const name of parts) {
      const key = current.key + name + "/";
      if (!current.children.has(name))
        current.children.set(name, {
          name,
          key,
          children: new Map(),
          files: [],
        });
      current = current.children.get(name);
      current.files.push(file);
    }
    current.children.set(file.path.split("/").pop(), {
      name: file.path.split("/").pop(),
      key: file.id,
      file,
      files: [file],
      children: new Map(),
    });
  }
  return root;
}
export function findings(reviews: Row[], risks: Row[]) {
  const rows: Row[] = [
    ...risks,
    ...reviews.flatMap((r) =>
      (r.result?.findings || []).map((f: Row) => ({
        ...f,
        reviewId: r.id,
        fileId: r.fileId,
        revision: r.requestedRevision,
        identity: JSON.stringify([
          f.symbol,
          f.category,
          f.startLine,
          f.problem,
        ]),
      })),
    ),
  ];
  const seen = new Set();
  return rows.filter((f) => {
    const key = JSON.stringify([f.fileId, f.revision, f.identity]);
    if (seen.has(key)) return false;
    seen.add(key);
    return f.resolution !== "RESOLVED" && !(f.resolvedAtRevision >= f.revision);
  });
}
export function scope(file?: Row, revision?: number) {
  return file && !file.deleted && (!revision || revision === file.revision)
    ? {
        fileId: file.id,
        revision: file.revision,
        label: file.path + " · latest r" + file.revision,
      }
    : { label: "Project" };
}
export function layout(hidden: number[], full: number, graph = false) {
  return (graph || full === 4 ? [0, 1, 2, 3, 4] : [0, 1, 2, 3]).filter((i) =>
    full >= 0 ? i === full : !hidden.includes(i),
  );
}
