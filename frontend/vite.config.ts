import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), 'TICKETFLOW_');
  return {
    plugins: [react()],
    server: {
      proxy: {
        '/api': { target: process.env.TICKETFLOW_BACKEND_URL ?? env.TICKETFLOW_BACKEND_URL ?? 'http://127.0.0.1:8080', changeOrigin: true },
        '^/agent/chat$': {
          target: process.env.TICKETFLOW_AGENT_URL ?? env.TICKETFLOW_AGENT_URL ?? 'http://127.0.0.1:8000',
          changeOrigin: true,
          configure(proxy) {
            proxy.on('proxyReq', request => request.removeHeader('cookie'));
            proxy.on('proxyRes', response => { delete response.headers['set-cookie']; });
          },
        },
      },
    },
  };
});
