// Run exclusively in a disposable Extension Development Host with synthetic folders.
const vscode=require('vscode'),assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs')
exports.run=async()=>{
  const roots=vscode.workspace.workspaceFolders
  assert.equal(roots.length,3)
  const extension=vscode.extensions.getExtension('projectpilot.project-pilot')
  assert(extension)
  const record={trusted:vscode.workspace.isTrusted,roots:roots.length,version:extension.packageJSON.version,checks:[]}
  if(!record.trusted){
    assert.equal(extension.isActive,false)
  }else{
    await extension.activate()
    const cfg=require(path.join(extension.extensionPath,'out/config.js'))
    const resolver=require(path.join(extension.extensionPath,'out/dependencyResolver.js'))
    for(const [index,file] of ['Main.java','app.ts','main.py'].entries()){
      const root=roots[index],uri=vscode.Uri.joinPath(root.uri,file)
      assert(await cfg.read(root,uri))
      assert.equal(await cfg.read(roots[(index+1)%3],uri),undefined)
      assert.equal(await cfg.read(root,vscode.Uri.joinPath(root.uri,'.evn')),undefined)
      const doc=await vscode.workspace.openTextDocument(uri)
      const symbols=await vscode.commands.executeCommand('vscode.executeDocumentSymbolProvider',doc.uri)
      record.checks.push({file,profiles:await resolver.detect(root),symbols:symbols?.length??0})
    }
  }
  fs.writeFileSync(path.join(__dirname,'../target/host10-result.log'),JSON.stringify(record))
}
