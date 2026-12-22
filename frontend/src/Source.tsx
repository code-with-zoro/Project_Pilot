import * as monaco from "monaco-editor/editor/editor.api";
import Worker from "monaco-editor/editor/editor.worker?worker";
import "monaco-editor/languages/definitions/java/register.js";
import "monaco-editor/languages/definitions/python/register.js";
import "monaco-editor/languages/definitions/typescript/register.js";
import "monaco-editor/languages/definitions/javascript/register.js";
import Editor, { DiffEditor, loader } from "@monaco-editor/react";
import { useEffect, useState, useLayoutEffect, useRef } from "react";
import { Row } from "./api";
Object.assign(self, { MonacoEnvironment: { getWorker: () => new Worker() } });
loader.config({ monaco });
export default function Source({
  source,
  original,
  line,
  endLine,
  select,
}: {
  source: Row;
  original?: Row;
  line: number;
  endLine: number;
  select: (s: string) => void;
}) {
  const diff = useRef<monaco.editor.IStandaloneDiffEditor | null>(null);
  useLayoutEffect(
    () => () => {
      const editor = diff.current;
      const models = editor?.getModel();
      editor?.setModel(null);
      models?.original.dispose();
      models?.modified.dispose();
      diff.current = null;
    },
    [],
  );
  const get = () =>
    document.documentElement.dataset.theme === "black" ? "vs-dark" : "vs";
  const [theme, set] = useState(get);
  useEffect(() => {
    const o = new MutationObserver(() => set(get()));
    o.observe(document.documentElement, { attributes: true });
    return () => o.disconnect();
  }, []);
  const language =
    (
      {
        py: "python",
        ts: "typescript",
        tsx: "typescript",
        js: "javascript",
        jsx: "javascript",
        java: "java",
      } as Row
    )[source.path.split(".").pop()] || "plaintext";
  const options = {
    readOnly: true,
    domReadOnly: true,
    links: false,
    minimap: { enabled: false },
    automaticLayout: true,
    fontSize: 13,
    scrollBeyondLastLine: false,
    renderSideBySide: false,
    originalEditable: false,
  };
  function mount(editor: monaco.editor.IStandaloneCodeEditor) {
    if (line > 0) {
      editor.setPosition({ lineNumber: line, column: 1 });
      const last = Math.min(
        editor.getModel()?.getLineCount() || line,
        Math.max(line, endLine),
      );
      editor.createDecorationsCollection([
        {
          range: new monaco.Range(line, 1, last, 1),
          options: {
            isWholeLine: true,
            className: "findingHighlight",
            linesDecorationsClassName: "findingMarker",
          },
        },
      ]);
      editor.revealLineInCenter(line);
    }
    editor.onDidChangeCursorSelection((e) =>
      select(editor.getModel()?.getValueInRange(e.selection) || ""),
    );
  }
  return original ? (
    <DiffEditor
      theme={theme}
      original={original.sourceText}
      modified={source.sourceText}
      language={language}
      options={options}
      onMount={(e) => {
        diff.current = e;
        mount(e.getModifiedEditor());
      }}
    />
  ) : (
    <Editor
      theme={theme}
      language={language}
      value={source.sourceText}
      options={options}
      onMount={mount}
    />
  );
}
