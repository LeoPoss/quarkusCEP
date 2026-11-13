import { defineConfig } from "@playwright/test";

// Demo pacing: SLOWMO=600 pnpm e2e --headed
export default defineConfig({
    testDir: "e2e",
    timeout: 120_000,
    use: {
        baseURL: "http://localhost:3000",
        video: "on",
        viewport: { width: 1440, height: 1000 },
        launchOptions: { slowMo: Number(process.env.SLOWMO ?? 0) },
    },
    webServer: [
        {
            command: "./gradlew quarkusDev",
            cwd: "../backend",
            url: "http://localhost:8080/constraints",
            reuseExistingServer: true,
            timeout: 300_000,
        },
        {
            command: "pnpm dev",
            url: "http://localhost:3000",
            reuseExistingServer: true,
            timeout: 120_000,
        },
    ],
});
