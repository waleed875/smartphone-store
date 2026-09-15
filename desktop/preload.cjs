const { contextBridge } = require('electron')

contextBridge.exposeInMainWorld('desktopApp', Object.freeze({
  platform: process.platform,
  version: process.versions.electron,
}))
