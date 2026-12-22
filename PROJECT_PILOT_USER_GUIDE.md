# Project Pilot user guide

For a searchable version with a collapsible index, choose **Read the setup guide** on the sign-in page or **Documentation** in the workbench.

## Contents

- [First steps](#first-steps)
- [Accounts and projects](#accounts-and-projects)
- [AI setup](#ai-setup)
- [Connect and sync](#connect-and-sync)
- [Knowledge Base](#knowledge-base)
- [Workbench panels](#workbench-panels)
- [Chat and project memory](#chat-and-project-memory)
- [Usage and troubleshooting](#usage-and-troubleshooting)

## First steps

### Your first session

Project Pilot connects a folder in VS Code to a project in your browser. The extension sends approved saves to the backend. The workbench shows files, dependencies and reviews. A selected chat model answers questions.

**1. Start small**  
Use a trusted local folder with one harmless example file. Save a file with a simple function you can recognize. Leave real secrets out of the folder.

**2. Prepare the browser**  
Start the backend, sign in, create a project and choose a network policy. Set up a CHAT model for reviews and questions. You can sync files without a model.

**3. Connect VS Code**  
Install Ppilot-vf1, pair the folder and turn on sharing. Send one saved file and verify it in Explorer before syncing a batch.

**4. Ask a question**  
Open that file, add Chat with + and check the attached path. Ask "What does this function return for empty input?" and press Send.

**Tip**  
The Knowledge Base is optional. Set up EMBEDDING only when you want document search and citations.

### Start the local application

Already seeing this guide in your browser? The web app is running. Bookmark its origin, including the port, for your next session.

**Prerequisites**  
For the bundled deployment you need Docker Desktop or Docker Engine with Compose, the garvsingh2703/project_pilot:vf-0-1 image, compose.release.yaml and your installation's private .env file. The extension and local AI servers are separate installations.

**New installation only**  
If you received a configured .env, keep it. Otherwise, copy .env.example to .env beside the Compose file. Set PILOT_PORT to an unused port and keep DB_USER set to pilot. Set WEBHOOK_PATH to a dedicated path such as /intake/ followed by a unique random value. The extension discovers the path during pairing.

**Private settings**  
On a new installation, run the next command four times in a terminal with OpenSSL installed. Assign a different output to each of DB_PASSWORD, BROKER_PASSWORD, JWT_SECRET and PROVIDER_ENCRYPTION_KEY. Leave CORS_ORIGIN empty for the bundled browser app. Never overwrite an existing installation's keys or commit .env.

```text
openssl rand -base64 32
```

**1. Load the image**  
If your administrator supplied a trusted image archive, run the following in the folder containing it. Skip this step if the image is installed.

```text
docker image load -i project-pilot.tar
```

**2. Start services**  
Start Docker. In a terminal in the folder containing the Compose file and .env, run these commands separately. The first can take several minutes.

```text
docker compose -f compose.release.yaml up -d --no-build --pull never --wait --wait-timeout 300
```

```text
docker compose -f compose.release.yaml ps
```

**3. Verify**  
Wait for healthy. Open http://localhost:`<PILOT_PORT>` using the port from your configuration in place of the entire placeholder. The browser and extension use the same origin. Backend online confirms that the app is reachable.

**4. Stop safely**  
Stop monitoring in VS Code, then use the command below. Run the start command again to resume. Keep the original .env and data volumes. Removing volumes deletes stored data.

```text
docker compose -f compose.release.yaml stop
```

### Install Pp for VS Code

Use desktop VS Code 1.85 or newer and a local folder you trust. The extension display name is Ppilot-vf1. Its publisher ID is Garv-Singh-2704.

**Extensions search**  
Open Extensions with Ctrl+Shift+X on Windows or Linux, or Cmd+Shift+X on macOS. Search for the exact identifier below. If available, verify the publisher and choose Install.

```text
@id:Garv-Singh-2704.ppilot-vf1
```

**VSIX installation**  
If you have the trusted release package instead, open Extensions, select the three-dot menu, choose Install from VSIX and select the .vsix file. Enable the extension and reload only if prompted.

**Open your project**  
Choose File > Open Folder and select the project root. For Spring Boot choose the folder with pom.xml or a Gradle build file. For MERN choose the common root of client and server. For Python choose the source root rather than a virtual environment.

**Verify**  
Look for the Project Pilot emblem in the left Activity Bar. Open the Command Palette with Ctrl+Shift+P or Cmd+Shift+P and type Project Pilot to find commands. Install matching language support for richer references.

## Accounts and projects

### Create an account and project

**1. Sign in**  
Choose Create account, enter your email and a password of 12 to 128 characters, and submit. Use Sign in with those credentials if prompted. This account belongs to the backend you opened.

**2. Create a project**  
Select New project in the top toolbar. Type a recognizable name such as Order service demo. Choose Create project. Cancel or press Escape to leave without creating it.

**3. Confirm the destination**  
Check the project selector. Open Connection & Providers and locate Backend origin and Project ID under VS Code. A project stores synced code, provider configuration, knowledge and conversations. Creating it does not upload files.

**4. Switch projects**  
Use the top selector. Confirm the name before changing providers, sending a question or deleting data. Switching in the browser does not reassign a paired VS Code folder.

### Rename or delete a project

**Rename**  
Select the project. Open Project settings using the sliders beside New project. Choose Rename, change the name and confirm. Keep using the same project ID.

**Delete**  
Stop monitoring and verify any backups first. Select the project, open Project settings and choose Delete project. Enter its exact name in the confirmation dialog and confirm deletion. Cancel if you only wanted to disconnect VS Code.

**Warning**  
Deleting a project permanently removes its stored project data. It does not remove your local source folder. Use Revoke to disconnect one integration while keeping the project.

### Navigation and saved state

Workbench shows your code. Connection & Providers manages pairing, models, limits and privacy. Knowledge Base holds project reference material. Documentation is this user guide.

**Back**  
Use the toolbar Back button to return to the previous page. Source has its own Back button for earlier file selections.

**Appearance**  
Use the sun or moon button to switch between White mode and Black mode. Use the index button here to widen the reading area. Expand a chapter to jump to a topic.

**Saved state**  
Many selections and drafts survive reload in the same browser tab. Do not rely on them as backups. Copy one-time tokens immediately. Sign out on shared computers.

## AI setup

### Choose a network policy

Open Connection & Providers > AI providers > Network policy. Choose a mode and confirm. Decide before pairing, since a policy change can require reconnection.

**OFFLINE**  
Use a local model server on this machine. Website imports and hosted AI are blocked. You can still sync to your local backend, inspect source and upload permitted documents for local indexing. Install and select local models if you need AI.

**LOCAL_WITH_DOCS**  
Keep AI processing local while allowing the backend to fetch approved public HTTPS documentation. Website hosts receive requests for the URLs you supply. Use this for local chat with web references.

**HOSTED**  
Allows external AI providers and approved website imports. Depending on your selected models, code, questions, review context and documentation may leave your machine. External requests may cost money. Confirm you have permission to share this project.

**Warning**  
Enabling a chat model can start pending reviews. Check the queue and budget first. Switching to a local policy deselects hosted providers. Recheck both model selections and reconnect the extension after a policy change.

### Pick a provider and purpose

A provider is a service that runs a model. The model name identifies the specific engine. Configure each purpose separately for the selected project.

**CHAT**  
Generates answers, explanations and AI reviews. Start here. Choose one CHAT provider and verify its card says Selected.

**EMBEDDING**  
Converts document passages and search questions into vectors for similarity search. Select a separate embedding model before indexing documents. A chat model name usually cannot be used here.

**OLLAMA**  
Run Ollama locally and install the models you intend to use. The suggested base address is http://127.0.0.1:11434. Use the exact installed names for chat and embeddings.

**LOCAL_OPENAI**  
Use a local server exposing an OpenAI-compatible API. Load a model and enter its loopback API base including port and any required /v1 path. For Docker, the backend routes local model calls to the host.

**OPENAI or GEMINI**  
Hosted options for chat and embeddings. Use a key issued by the chosen service and a model available to that key. Save a separate configuration for each purpose.

**CLAUDE or GROQ**  
Hosted chat options in this interface. To index documents, also select an embedding provider supported by your policy.

### Fill in the provider form

**1. Provider and purpose**  
Under Add provider choose the service first, then CHAT or EMBEDDING. The choices and suggested values change with the service.

**2. Endpoint**  
The provider API base differs from your Project Pilot backend origin. Hosted endpoints are preset. For local providers use localhost or 127.0.0.1 with the actual model server port. Do not append a chat request path.

**3. Model**  
Enter the exact model ID shown by your provider or local server. Suggestions can become outdated. Confirm your account has access.

**4. API key**  
Use a provider key for hosted services. Local servers may not require one. Keep it out of chat and source files. A blank key during editing keeps the saved key. Re-enter it when changing a keyed local endpoint.

**5. Temperature**  
Optional chat setting for response variability. Lower values favor more consistent answers. Leave blank for the model default, especially if your provider rejects custom values.

**6. Max tokens**  
Caps generated output per chat request. A small cap may cut off a review. Start with the suggested value and stay within the selected model and project limits.

**7. Timeout (s)**  
How long to wait for the model. Start at 30 seconds. For slow local models, increase it within the allowed 1 to 120 seconds.

### Save, test and select

**1. Save provider**  
Saves the configuration. Check the provider card for the expected model and purpose. External means a hosted endpoint. Loopback means a local endpoint.

**2. Test**  
Sends a probe to the configured model. A hosted test can incur charges. Read the result and resolve errors before continuing.

**3. Select**  
Makes that provider active for its purpose. Check for Selected instead of Inactive. Saving or testing alone does not activate the model.

**4. Verify chat**  
Open Workbench > Chat. Confirm the model name beside the composer. Ask a small question and wait for a saved reply. Repeat setup for EMBEDDING before using Knowledge Base.

**Manage**  
Edit changes a saved configuration. Cancel edit leaves it unchanged. Delete removes the provider configuration. Select a replacement before removing a model needed for ongoing work.

## Connect and sync

### Pair a folder

Keep the browser and VS Code open side by side. Use the Project Pilot connection flow for this workbench.

**1. Browser**  
Select your project. In Connection & Providers find Backend origin and Project ID. Copy the displayed values exactly. The origin includes the protocol and port, without a page route.

**2. VS Code**  
Click the Project Pilot emblem and choose Connect folder. Select the intended trusted folder. Enter the backend origin and Project ID. Use the information button beside a field if needed.

**3. Workspace ID**  
Copy the ID proposed by the extension. It identifies the local folder. Paste it into Workspace ID in the browser and click Generate token.

**4. Integration token**  
Choose Copy token immediately. Paste it in the masked integration token field in VS Code. This credential is different from your login password and provider key. Dismiss hides the one-time display.

**5. Finish**  
Choose Connect folder. Verify the project, destination and policy shown by the extension. Pairing leaves Pilot: OFF until you explicitly start sharing.

**Tip**  
Keep the same project and workspace pairing when you want edits to update existing files. Direct POST is a separate receiver workflow and is unnecessary for this setup.

### Share and sync files

**1. Check exclusions**  
Review the folder before enabling sharing. Add a .pilotignore or .projectpilotignore file at its root for extra private paths. For example, put the following pattern on its own line.

```text
internal/
```

**2. Enable sharing**  
Click Pilot: OFF on the status bar and confirm Start after checking the receiver and policy. Start Monitoring also enables monitoring for a chosen folder. Pilot: ON indicates sharing is enabled.

**3. Send one file**  
Open a saved, eligible source file. Run Project Pilot: Send Current Context from the Command Palette. Use Show Receiver Link to verify the destination discovered during pairing.

**4. Sync existing files**  
Run Sync Project Files. Check the proposed selection and approve the batch. Repeat for remaining batches as needed. Sync does not delete server files simply because they were absent from a batch.

**5. Continue working**  
Save an eligible change in VS Code. Monitoring sends saved changes during this session. Open the same file in Source and inspect its latest revision. Unsaved editor text stays local.

**6. Pause**  
Click Pilot: ON or run Stop Monitoring to stop sharing across folders. While off, automatic saves, manual sends and batch sync are blocked. Re-enable after an extension host restart.

**Privacy**  
Common secrets, .env and .evn files, private keys, dependency directories, virtual environments, build outputs, lockfiles and package manifests are excluded. Ignore rules also apply. Review your source for embedded secrets yourself.

### Verify the connection

**Backend**  
Backend online indicates the web app can reach the server. Live indicates workbench updates. Neither proves a file was received.

**Extension**  
Check the Pp status strip and the integration card in Connection & Providers. ACTIVE with a recent Heartbeat indicates contact. Expand Connection diagnostics for details. A heartbeat alone does not confirm an upload.

**Receipt**  
Run Show Last Analysis Status in VS Code. After a successful send, look for a newer Last event. If you have an event receipt ID, paste it into Event receipt and click Check event.

**Source**  
Open Explorer, find your file, and check its contents in Source. Save a harmless change and verify the new revision. This confirms the full transfer.

**Review**  
Check the pending count and open Analysis > Reviews. A received file can still be waiting for AI processing. A completed review may have zero findings.

### Replace tokens or disconnect

**Workspace already registered**  
Check the folder and project first. Replace token invalidates the old connection. Copy the replacement and reconnect that folder. Cancel if the existing connection should stay active.

**EXPIRED**  
Use Rotate and confirm replacement. Paste the new credential into Connect folder. Reconnect after any policy or destination change.

**REVOKED**  
Reissue token creates a fresh credential for a revoked workspace. Use Revoke to stop that integration on the backend.

**Forget Folder Connection**  
Clears credentials for the chosen folder in VS Code. Also revoke the server integration if the connection is no longer needed. Neither action is a project deletion.

## Knowledge Base

### Import documentation from websites

Website import adds individual reference pages to this project. It does not crawl a whole website. Use public material you are allowed to process.

**1. Prepare**  
Choose LOCAL_WITH_DOCS or HOSTED and select an EMBEDDING provider. A hosted embedding service can receive document passages and search text.

**2. Approve the host**  
Ask the installation owner to check DOCUMENTATION_HOSTS. For the bundled installation, this is a comma-separated list of exact hostnames in the private .env. An example for a Java and Python project follows. Keep existing approved hosts that are still needed.

```text
DOCUMENTATION_HOSTS=docs.spring.io,docs.python.org
```

**3. Apply configuration**  
If you manage the installation and changed the list, rerun the Compose start command in First steps. This can briefly interrupt service. Check backend health before continuing.

**4. Add a page**  
Open Knowledge Base > Website. Paste up to ten direct HTTPS page addresses, one per line. For example, if docs.python.org is approved, try the following page.

```text
https://docs.python.org/3/tutorial/errors.html
```

**5. Describe it**  
Enter the framework or library name, its version and the language where applicable. For the example, use Python and the Python version your project targets. Leave unknown values blank. Choose NORMAL to start.

**6. Submit**  
Click Add pages. Check Sources > Index details and wait for COMPLETED. Then run Preview retrieval with a question such as "How does Python handle exceptions?"

**Tip**  
Use the final public URL. The importer rejects explicit ports, login credentials, query strings and fragments. Redirects are not followed. A browser login or a page that requires scripts may hide the actual content from the importer.

### Upload a local document

**1. Prepare**  
Choose an embedding model appropriate to the network policy. Use a local model for documents that must stay on this machine.

**2. Upload**  
Open Knowledge Base > Upload. Choose a PDF, DOCX, Markdown, TXT or HTML file of up to 5 MiB. Enter the framework, version and language if known. Select priority and click Upload document.

**3. Check the index**  
The index makes passages searchable. Submitted means the request was accepted. Look for COMPLETED under Sources. If a scanned PDF contains no extractable text, use a permitted text version.

### Priorities and retrieval preview

**HIGH**  
Give a relevant source a small ranking advantage. Useful for a project-specific standard. This does not guarantee a match.

**NORMAL**  
Default ranking. Start here for general documentation.

**LOW**  
Reduce the preference for a reference you still want available.

**DISABLED**  
Exclude the source from future retrieval while keeping its record.

**Preview retrieval**  
Enter a concrete question under Retrieval preview, then choose Preview retrieval. Inspect the returned passages and expand Citation. Check the source version and wording before relying on an answer.

**Use in chat**  
Open Chat in the same project and ask a related question. For example, "Using the indexed Python guide, how should I handle a missing key here? Cite the passage if available." Relevant passages can be retrieved automatically. Verify quotations against the original.

### Update or remove sources

**Filter sources**  
Find an existing document by name. Change its priority from the dropdown. Open Index details to inspect the state and indexing information.

**Reindex**  
Use after correcting a failed provider, changing the embedding model or updating a website. This can fetch the page again and incur embedding charges. Reindex uploaded files from their stored contents. Upload a new file for revised local content.

**Delete document**  
Removes the source and can invalidate dependent review or conversation history. Choose DISABLED instead if you only want to stop future retrieval.

## Workbench panels

### Arrange your workspace

**Focus**  
Click Explorer, Source, Analysis, Chat or Graph in the left Panels bar to work in just that panel. Click the sidebar icon beside Panels to minimize it. The remaining icons still switch panels. Expand it to see the split controls.

**Combine**  
Click + next to a panel to add it to your view. Click minus to remove it. At least one panel stays open. Drag a divider to resize. On narrow screens scroll sideways or use fewer panels.

**Maximize and Restore**  
Use the diagonal arrows in a panel header for a temporary single-panel view. Choose Restore to return to the split layout.

**Show all**  
Opens all five panels. Dock chat places the conversation underneath the others. Click again to return to columns. Reset layout restores the starting layout and clears saved divider sizes.

**Try it**  
Choose Explorer, then + Source and + Analysis. Open a file and inspect its review. Add Chat for questions or Graph for callers. The footer shows pending reviews and the number of files involved.

### Explorer and Source

**Explorer**  
Filter paths to find a file. Expand all or Collapse all changes the tree. Use the arrow to open a folder and click its name to scope the view. Badges summarize reported findings. Click a file to read it.

**Recent uploads**  
When viewing a folder or project, click a path to inspect it. Clear hides the current upload list without deleting files or revisions. Show all in Source restores the list.

**Source revision**  
Latest follows the current saved copy. Choose an earlier revision for historical code. Older and Newer page through long histories. Copy path copies the relative file path. Back returns to the previous source selection.

**Compare with**  
Choose an earlier revision to inspect differences. Review Risk changes in Analysis where available. Clear the comparison to return to the single source. Make edits in VS Code because the browser editor is read-only.

### Analysis and finding severity

**Scope**  
Select a file, folder or project. Analysis combines the latest 100 reviews with reported risks. The queue count covers the project. Several reviews may refer to one file.

**Filter**  
The severity menu counts open findings in the current scope. CRITICAL and HIGH deserve prompt investigation. MEDIUM and LOW indicate lower estimated impact. INFO is informational. A zero count means no matching open findings in this view. It does not prove every file passed review.

**Search**  
Filter findings by path, problem, symbol or explanation. Choose Clear filters to reset. View project findings widens the scope. Review summaries remain separate from severity filtering.

**Investigate**  
Open a finding to show its reviewed revision and highlighted lines beside Analysis. Read Why this matters, Suggested fix and any proposed code. Expand Confidence and citations. Verify the evidence and reproduce the problem before changing code.

**Follow links**  
Under Connected files choose a caller or dependency. Unsynced paths cannot open until received. Return to finding restores the original location. Ask about this finding opens Chat with evidence attached.

**Resolve**  
Make the change in VS Code, save, confirm receipt and test the outcome. Mark resolved records your decision. It does not edit or validate code. Review & risk history lets you revisit earlier revisions.

### Run a review

Select the latest version of a synced file. Open Analysis, choose Review mode and click Run review. AI operations require a selected CHAT provider and available budget.

**QUICK_REVIEW**  
Start here for focused feedback on a change.

**DEEP_REVIEW**  
Ask for a broader examination of behavior and edge cases.

**SECURITY_REVIEW**  
Review potential security concerns and defensive improvements.

**PERFORMANCE_REVIEW**  
Look for inefficient processing and resource use.

**ARCHITECTURE_REVIEW**  
Examine structure, responsibilities and coupling.

**IMPACT_ANALYSIS**  
Ask how a change could affect connected code.

**CODE_EXPLANATION**  
Request an explanation of what the implementation does.

**Progress**  
PENDING waits for processing. PROCESSING is running. RETRY_WAIT is scheduled for another attempt. COMPLETED has a result. For FAILED, read the reason under Reviews and correct the cause before Retry. A retry may cost money.

### Assess change impact

**Analyze risks**  
Uses available static evidence to examine changes and reported relationships. Start here when you want to inspect a change without requesting AI reasoning.

**AI impact**  
Adds model reasoning to the impact request. Check the provider, policy and budget before running. Review the result for supporting evidence, assumptions and coverage gaps.

**Dependencies**  
Expand Dependencies on the latest revision to see available symbols and references. The project-wide Graph panel helps you follow those relationships.

### Explore the dependency graph

**Read the arrows**  
Caller points to dependency. If Controller calls Service, Controller uses Service and Service is used by Controller. A link count groups reported references. Isolated files have no reported links.

**Find a file**  
Select Graph, type in Find a file and click a result or press Enter. Click a node for Uses and Used by lists. Click a listed neighbor to follow the connection.

**One hop**  
After selecting a node, choose One hop to keep direct neighbors in view. Overview clears the selection and restores the whole graph. Drag empty space to pan and use the zoom controls to change scale.

**Open source**  
Double-click a synced node or select Open source. The graph remains beside Source. A dashed unsynced entry needs a matching upload before its code can open.

**Coverage**  
Graph edges come from reported references. Dynamic imports, framework injection and cross-service calls can be missing. Missing links are not proof that a change has no callers.

## Chat and project memory

### Start your first chat

**1. Check the model**  
Open Chat. If a model is missing, go to Connection & Providers and select a tested CHAT provider. You can chat without an embedding model.

**2. Choose a conversation**  
Use the dropdown to reopen a thread. The plus inside Chat creates a named conversation. Sending your first question can create Project discussion automatically.

**3. Choose context**  
Expand the label above the question box. Project asks a general question. Latest file attaches the selected current file. Check the displayed path before typing. Selecting a different file does not automatically replace an existing draft's attachment.

**4. Ask**  
Try "What does this file do? Explain its inputs, outputs and one edge case." Press Enter or click the up arrow. Shift+Enter inserts a line break. Stop interrupts a request.

**5. Follow up**  
Ask "What test would confirm that behavior?" in the same conversation. The model receives limited context, so name important files and verify its claims. Use First page and Next page in long histories.

**6. Delete a conversation**  
Select the correct thread, click the trash icon and confirm. This removes the conversation. To keep it, start another thread instead.

### Ask about specific lines

**Quote selection**  
Show Source and Chat together. Select code in Source, expand the context control and choose Quote selection. Check the inserted excerpt and revision before sending. Historical selections may use project context with a quoted excerpt.

**From Analysis**  
Click Ask about this finding. Expand the attachment to inspect the file, lines, explanation and available reference excerpts. Choose Detach to remove the finding context. Sending with a blank question while a finding is attached requests an explanation, fix and test.

**Example**  
"What input triggers this issue? Explain how it reaches the caller and suggest a minimal fix. Which details are assumptions?"

**Changed file**  
If the attached revision has changed, select the latest file again or reopen the relevant finding. For a stopped or interrupted response, check saved history before retrying to avoid duplicate requests.

### Save project decisions

Open Connection & Providers > Usage & privacy > Project memory. Review the summary and its state. Under Confirmed decisions, record facts you have verified, then choose Save decisions.

**Example**  
"The orders API returns an empty list when there are no matches. Controllers must preserve that contract." Avoid passwords, tokens and private personal details. Project memory can be included in model context.

## Usage and troubleshooting

### Budgets and usage history

Open Connection & Providers > Usage & privacy. Check requests today, charged tokens and remaining allowance. Expand Cost & usage or Usage history. Previous and Next move between pages.

**Project limits**  
dailyTokens and monthlyTokens cap token usage over each period. maxTokens limits the token budget for one request, including context. This differs from the output cap on a CHAT provider.

**Request controls**  
concurrent limits simultaneous requests. requestsPerMinute controls request rate. dailyEmbeddings caps embedding requests per day. Indexing one document can require several requests.

**Spending**  
dailyUsd and monthlyUsd set estimated spending ceilings. Pricing data must be available for cost limits to work. Check your provider's own billing dashboard for actual charges. Use Save settings to apply changes.

### Retention and permanent erasure

**Retention & erasure**  
historyDays, documentDays, chatDays and memoryDays specify retention periods. quotaBytes is the project storage allowance in bytes. Review existing settings before saving changes.

**Purge expired**  
Permanently removes eligible expired items after confirmation. Back up anything you need before purging.

**Warning**  
Erase project content is a separate destructive operation. It asks for an exact confirmation phrase and removes stored content. Do not use it to clear upload stamps, stop syncing or troubleshoot a connection.

### Connection problems

**No workspace folders**  
Use File > Open Folder in VS Code. Check that the extension is enabled in the same trusted local window. Restart monitoring after an extension host reload.

**403 or 409 during pairing**  
Confirm the signed-in account, project, origin and proposed workspace ID. For a registered workspace, choose Replace token only if you intend to disconnect the old client. Reconnect after rotation. Never paste API keys into the integration token field.

**No files received**  
Verify Pilot: ON, the selected folder, saved contents and exclusions. Send one eligible file. Check Last event, then confirm the browser is showing the same project. Use the original browser origin and tab to keep session state.

**Backend unavailable**  
Start Docker, check Compose status and use the configured port. If the image is missing, obtain the bundled image from your installation owner. Keep the original data volumes and environment file.

### AI and indexing problems

**Chat will not send**  
Confirm the CHAT card is Selected, the policy permits it and the attached revision is current. Check the provider test, project limits and the message length. Shorten long questions or excerpts.

**Model errors**  
For 401 or 403 check credentials and provider access. For 404 check the model ID and endpoint. For 429 inspect quota and rate limits. For timeouts or 503 wait and test again before retrying a batch.

**Reviews remain pending**  
Check the selected model, pending count, usage limits and provider availability. A rejected review may fail validation even when the model responded. Investigate before retrying.

**Website rejected**  
Check the exact approved host, network policy and direct HTTPS URL. Remove query parameters and fragments. Use an allowed document upload if a permitted page cannot be fetched directly.

**Empty retrieval**  
Confirm COMPLETED, an enabled priority and the correct embedding model. Try a specific phrase from the source. Reindex after changing embedding models. A successful CHAT test alone cannot verify retrieval.
