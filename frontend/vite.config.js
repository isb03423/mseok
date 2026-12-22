import { readFileSync } from 'node:fs';
import { fileURLToPath, URL } from 'node:url';
import { cwd } from 'node:process';

import { defineConfig, loadEnv } from 'vite';
import vue from '@vitejs/plugin-vue';
import vueDevTools from 'vite-plugin-vue-devtools';
import UnoCSS from 'unocss/vite';

// https://vite.dev/config/
export default defineConfig(({ command, mode }) => {
    const env = loadEnv(mode, cwd(), ['API_PROXY_TARGET', 'CAMERA_PLAYBACK_PROXY_TARGET']);
    const isHttps = command === 'serve' && mode === 'https';

    return {
        plugins: [UnoCSS(), vue(), vueDevTools()],
        resolve: {
            alias: {
                '@': fileURLToPath(new URL('./src', import.meta.url)),
            },
        },
        server: {
            host: isHttps ? 'localhost' : '0.0.0.0',
            ...(isHttps && {
                https: {
                    key: readFileSync(new URL('./.certs.local/localhost-key.pem', import.meta.url)),
                    cert: readFileSync(new URL('./.certs.local/localhost.pem', import.meta.url)),
                },
            }),
            proxy: {
                // 프론트 주소의 Host를 유지해 브라우저의 Origin과 일치시킵니다.
                '/api': { target: env.API_PROXY_TARGET || 'http://127.0.0.1:8080' },
                // 개발 중에는 브라우저가 같은 주소에서 AI 백엔드의 재생 목록과 영상 조각을 읽습니다.
                ...(env.CAMERA_PLAYBACK_PROXY_TARGET && {
                    '/camera-playback/': { target: env.CAMERA_PLAYBACK_PROXY_TARGET },
                }),
            },
        },
    };
});
