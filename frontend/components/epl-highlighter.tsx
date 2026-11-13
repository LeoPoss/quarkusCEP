"use client";

import dynamic from "next/dynamic";
import { useTheme } from "next-themes";
import eql from "@/langs/eql.tmLanguage.json";

const ShikiHighlighter = dynamic(() => import("react-shiki"), {
    ssr: false,
    loading: () => (
        <pre className="text-[10px] font-mono border border-divider rounded p-2 bg-default-50 text-default-500 overflow-x-auto">
            <code>Loading syntax highlighter...</code>
        </pre>
    ),
});

interface EplHighlighterProps {
    code: string;
    className?: string;
}

export function EplHighlighter({ code, className }: EplHighlighterProps) {
    const { resolvedTheme } = useTheme();

    return (
        <ShikiHighlighter
            className={className ?? "text-[10px] border border-divider rounded overflow-x-auto"}
            language={eql as any}
            theme={resolvedTheme === "dark" ? "material-theme-darker" : "material-theme-lighter"}
        >
            {code.trim()}
        </ShikiHighlighter>
    );
}
