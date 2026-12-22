import { clearViews, useView } from "./viewState";
import { marked, type Token } from "marked";
import { useState, useRef, useLayoutEffect, Fragment } from "react";
import { Plus, ArrowUp, Trash2 } from "lucide-react";
import { Row, api, useAction, useData, events, request, useAbort } from "./api";
// Render a small Markdown subset as React text. Never load model-provided URLs or HTML.
function blocks(tokens: Token[]): React.ReactNode {
  return tokens.map((t, i) => {
    const inner = () =>
      "tokens" in t && t.tokens
        ? blocks(t.tokens)
        : "text" in t
          ? t.text
          : t.raw;
    switch (t.type) {
      case "space":
        return null;
      case "paragraph":
        return <p key={i}>{inner()}</p>;
      case "heading":
        return <h3 key={i}>{inner()}</h3>;
      case "code":
        return (
          <pre key={i}>
            <code>{t.text}</code>
          </pre>
        );
      case "codespan":
        return <code key={i}>{t.text}</code>;
      case "strong":
        return <strong key={i}>{inner()}</strong>;
      case "em":
        return <em key={i}>{inner()}</em>;
      case "br":
        return <br key={i} />;
      case "blockquote":
        return <blockquote key={i}>{inner()}</blockquote>;
      case "list": {
        const Tag = t.ordered ? "ol" : "ul";
        return (
          <Tag key={i}>
            {t.items.map((item: { tokens: Token[] }, j: number) => (
              <li key={j}>{blocks(item.tokens)}</li>
            ))}
          </Tag>
        );
      }
      default:
        return <Fragment key={i}>{inner()}</Fragment>;
    }
  });
}
function Message({ body }: { body: string }) {
  try {
    return <div className="prose">{blocks(marked.lexer(body))}</div>;
  } catch {
    return <div className="text">{body}</div>;
  }
}
export default function Chat({
  base,
  context,
  quote,
  attachment,
  detach,
  files,
}: {
  base: string;
  context: Row;
  quote: string;
  attachment?: Row;
  detach: () => void;
  files: Row[];
}) {
  const providers = useData(
    "/providers?projectId=" + base.split("/")[2],
    15000,
  );
  const model = providers.data?.find((p) => p.selected && p.purpose === "CHAT");
  const path = base + "/conversations",
    chats = useData(path),
    [choice, pick] = useView(base, "Chat.choice", ""),
    [draft, write] = useView(base, "Chat.draft", ""),
    [pin, set] = useView<Row | null>(base, "Chat.pin", null),
    [partial, delta] = useState(""),
    [after, page] = useView(base, "Chat.after", 0);
  const id = choice || chats.data?.[0]?.id,
    url = "/conversations/" + id,
    messages = useData(id ? url + "/messages?after=" + after : ""),
    a = useAction(),
    controller = useAbort();
  const log = useRef<HTMLDivElement>(null);
  useLayoutEffect(() => {
    if (log.current) log.current.scrollTop = log.current.scrollHeight;
  }, [id, messages.data?.at(-1)?.seq, partial]);

  const attached = attachment || pin || context,
    stale =
      attached.fileId &&
      !files.some(
        (f) =>
          f.id === attached.fileId &&
          f.revision === attached.revision &&
          !f.deleted,
      );
  const question =
    draft.trim() ||
    (attachment
      ? "Why could this fail, under what conditions, and how should I fix and test it?"
      : "");
  const outgoing = attachment ? question + "\n\n" + attachment.note : draft;
  const ready =
    !!model && !stale && !!question && outgoing.length <= 6000 && !a.busy;
  async function create(title: string) {
    const chat = await api(path, "POST", { title });
    pick(chat.id);
    page(0);
    return chat.id;
  }
  async function send() {
    const thread = id || (await create("Project discussion"));
    const c = (controller.current = new AbortController());
    delta("");
    let done = false,
      reason = "";
    try {
      await events(
        await request(
          "/conversations/" + thread + "/stream",
          "POST",
          { message: outgoing, fileId: attached.fileId },
          c.signal,
        ),
        (kind, data) => {
          if (kind === "error") reason = data.reason || "STREAM_FAILED";
          if (kind === "delta") delta((v) => v + data.text);
          if (kind === "done") done = data.saved === true;
        },
      );
    } catch (e) {
      if (c.signal.aborted)
        throw Error("Stopped. Your question is saved as a draft.");
      throw e;
    }
    if (reason || !done) {
      if (id) void messages.refetch();
      const hints: Record<string, string> = {
        CONFLICT: "Check your selected chat model and project network mode.",
        FORBIDDEN: "Check project access and network policy.",
        TOO_MANY_REQUESTS: "Usage limit reached. Check quota before retrying.",
        BAD_GATEWAY:
          "The provider could not finish. Verify the model and API key in Connection & Providers.",
        UNPROCESSABLE_ENTITY:
          "The provider rejected this request. Check the model and message size.",
        GATEWAY_TIMEOUT: "The provider timed out. Try a shorter question.",
      };
      throw Error(
        hints[reason] ||
          "Chat interrupted. Your draft is saved. Check the conversation before resending.",
      );
    }
    delta("");
    write("");
    detach();
    set(null);
  }
  return (
    <div className="column fill chatRoom">
      <div className="row controls">
        <select
          disabled={a.busy}
          aria-label="Conversation"
          value={id || ""}
          onChange={(e) => {
            write("");
            detach();
            set(null);
            pick(e.target.value);
            page(0);
          }}
        >
          {chats.data?.map((c) => (
            <option key={c.id} value={c.id}>
              {c.title}
            </option>
          ))}
        </select>
        <button
          disabled={a.busy}
          title="New conversation"
          onClick={() => {
            const title = prompt("Conversation title");
            if (title) a.run(() => create(title));
          }}
        >
          <Plus />
        </button>
        <button
          title="Delete conversation"
          disabled={!id || a.busy}
          onClick={() => {
            if (confirm("Delete this conversation?"))
              a.run(async () => {
                await api(url, "DELETE");
                clearViews(base, "Chat.");
                write("");
                detach();
                set(null);
                pick("");
                page(0);
              });
          }}
        >
          <Trash2 />
        </button>
      </div>
      <div ref={log} className="scroll fill transcript">
        {chats.error?.message || messages.error?.message}
        {after > 0 && <button onClick={() => page(0)}>First page</button>}
        {!messages.data?.length && (
          <p className="chatEmpty">
            <strong>What would you like to explore?</strong>
            Ask about a file or explore project decisions. Responses use your
            selected chat provider.
          </p>
        )}
        {messages.data?.map((m) => (
          <article
            className={m.speaker.toLowerCase() === "user" ? "mine" : "reply"}
            key={m.seq}
          >
            <small>
              {m.speaker.toLowerCase() === "user" ? "You" : "Project Pilot"}
            </small>
            <Message body={m.body} />
          </article>
        ))}
        {messages.data?.length === 100 && (
          <button onClick={() => page(messages.data!.at(-1)!.seq)}>
            Next page
          </button>
        )}
        {partial && (
          <article>
            Partial response
            <Message body={partial} />
          </article>
        )}
      </div>
      <div className="composer">
        {attachment ? (
          <div className="row">
            <details>
              <summary>{attachment.label}</summary>
              <pre>{attachment.note}</pre>
            </details>
            <button onClick={detach} disabled={a.busy}>
              Detach
            </button>
          </div>
        ) : (
          <details className="context">
            <summary>
              {attached.label} {stale && "Changed - reattach"}
            </summary>{" "}
            <div className="row wrap">
              <button
                disabled={a.busy}
                onClick={() => set({ label: "Project" })}
              >
                Project
              </button>
              {context.fileId && (
                <button disabled={a.busy} onClick={() => set(context)}>
                  Latest file
                </button>
              )}
              {quote && (
                <button
                  disabled={a.busy}
                  onClick={() => {
                    write(draft + "\n" + quote + "\n");
                    set(attached);
                  }}
                >
                  Quote selection
                </button>
              )}
            </div>
          </details>
        )}
        <textarea
          rows={1}
          onKeyDown={(e) => {
            if (
              e.key === "Enter" &&
              !e.shiftKey &&
              !e.nativeEvent.isComposing
            ) {
              e.preventDefault();
              if (ready) a.run(send, "");
            }
          }}
          aria-label="Question"
          disabled={a.busy}
          placeholder={
            attachment
              ? "Ask about this finding or send for an explanation"
              : "Ask a question..."
          }
          value={draft}
          onChange={(e) => {
            if (!pin && !attachment) set(context);
            write(e.target.value);
          }}
        />
        <div className="row">
          {" "}
          <small>
            {model ? (
              model.model
            ) : (
              <a href="#/connection">
                Select a chat model in Connection &amp; Providers
              </a>
            )}
          </small>
          {a.busy ? (
            <button onClick={() => controller.current?.abort()}>Stop</button>
          ) : (
            <button
              aria-label="Send"
              title="Send (Enter)"
              className="primary"
              disabled={!ready}
              onClick={() => a.run(send, "")}
            >
              <ArrowUp />
            </button>
          )}
        </div>{" "}
        {stale && attachment && (
          <small>File changed. Reopen the latest finding.</small>
        )}
        {outgoing.length > 6000 && (
          <small>
            Shorten your question by {outgoing.length - 6000} characters.
          </small>
        )}
        {a.notice}
      </div>
    </div>
  );
}
