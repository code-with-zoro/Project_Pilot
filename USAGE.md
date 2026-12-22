# From a saved file to a review

[Install first](SETUP.md) · [Detailed controls](PROJECT_PILOT_USER_GUIDE.md)

## Create and pair

1. Register in the local browser app. Select **New project**, enter a name and confirm. Keep the same project selected throughout pairing.
2. Open **Connection & Providers** and copy the project ID. In VS Code open a trusted folder, choose the Project Pilot icon and select **Connect folder**.
3. Enter the browser origin, including its port, and the project ID. Copy the generated workspace ID back to the workbench. Select **Generate token** and paste the token into the masked VS Code field. Confirm the connection. The upload path is discovered automatically.
4. Check the integration status and heartbeat. If pairing fails, confirm the signed-in account owns the selected project and use the current workspace ID. Keep the token private.

## Verify sharing before a full sync

In V2, open **Privacy Controls**, choose the workspace root and preview files. Add exclusions through Explorer or save a file named `.pilotignore` in the root. For example:

```gitignore
private/
**/*.personal.json
```

Enable sharing only after checking the preview. Save a harmless file, for example `sample.py` containing `def double(x): return x * 2`. Look for it in Explorer. Change the expression and save again. The same path should show a newer revision. Turn sharing off to stop new submissions. Previously delivered revisions remain on the server.

## Configure intelligence

- **OFFLINE** keeps provider calls disabled. Use it to inspect synchronized files. Reviews can remain queued.
- **LOCAL** uses a model service you run separately. From Docker Desktop, a host service may be reachable through `host.docker.internal`. Test connectivity from the provider card.
- **HOSTED** can send code and documents to an external provider and incur charges. Review queued work before enabling it.

Choose a provider, configure its endpoint, model and credentials as required, then **Test** and **Select** it for **CHAT**. For document retrieval, configure **EMBEDDING** too. In Knowledge Base, upload a guide or import a permitted website and wait for indexing. Check retrieval before relying on citations.

## Read a finding and ask a question

Choose a file in Explorer. In Analysis expand **Reviews** and the completed file entry. Clear severity filters if nothing matches. Open a finding to jump to the reviewed revision. Choose **Ask about this finding**, check the attached path and ask “What input would trigger this problem, and what test would catch it?”

Use Graph to explore connected files. Select a panel to focus it or press **+** to add another. Drag dividers to resize. Use the project menu to rename or delete a project. Deletion removes project data permanently. Revoke the integration instead if you only want to disconnect VS Code.
