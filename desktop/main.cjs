const { app, BrowserWindow, shell } = require('electron')
const path = require('node:path')

const serverUrl = process.env.APP_SERVER_URL || 'http://127.0.0.1:8080'
const allowedOrigins = new Set([
  new URL(serverUrl).origin,
  'http://127.0.0.1:8080',
  'http://localhost:8080',
  'http://127.0.0.1:5173',
])

function isAllowed(url) {
  try {
    return allowedOrigins.has(new URL(url).origin)
  } catch {
    return false
  }
}

function createWindow() {
  const win = new BrowserWindow({
    width: 1440,
    height: 920,
    minWidth: 1100,
    minHeight: 720,
    show: false,
    backgroundColor: '#f8fafc',
    title: 'متجر الهواتف الذكية',
    webPreferences: {
      preload: path.join(__dirname, 'preload.cjs'),
      nodeIntegration: false,
      contextIsolation: true,
      sandbox: true,
      webSecurity: true,
    },
  })

  win.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('https://')) shell.openExternal(url)
    return { action: 'deny' }
  })

  win.webContents.on('will-navigate', (event, url) => {
    if (!isAllowed(url)) event.preventDefault()
  })

  win.once('ready-to-show', () => win.show())
  win.loadURL(serverUrl)
}

app.whenReady().then(() => {
  createWindow()
  app.on('activate', () => {
    if (BrowserWindow.getAllWindows().length === 0) createWindow()
  })
})

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit()
})
