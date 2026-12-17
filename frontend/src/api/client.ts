import axios from 'axios'

// Keep authentication and response handling in the desktop app for now.
// Business-specific API modules can be extracted around this shared client.
export const api = axios.create({ baseURL: '/api' })
