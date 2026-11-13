"use client";

import { Card, EmptyState, ScrollShadow } from "@heroui/react";
import { useQuery } from "@tanstack/react-query";
import { useState } from "react";
import { api } from "@/lib/api";
import { formatTimeStr } from "@/lib/format-time";
import type { Constraint, ConstraintStatus } from "@/lib/types";
import type { SignalLogEntry } from "@/components/signal-injection";

interface TraceEvent {
    eventType: string;
    payload?: Record<string, string>;
    timestamp: number;
}

interface ExecutionLog {
    timestamp: number;
    type: string;
    message?: string;
}

interface Entry {
    kind: "task" | "signal" | "auto" | "status";
    timestamp: number;
    title: string;
    detail?: string;
    status?: ConstraintStatus;
}

const kindStyle: Record<Entry["kind"], { dot: string; label: string }> = {
    task: { dot: "bg-blue-500", label: "task" },
    signal: { dot: "bg-purple-500", label: "signal" },
    auto: { dot: "bg-amber-500", label: "auto" },
    status: { dot: "bg-default-400", label: "status" },
};

const statusText = {
    INIT: "text-default-500",
    FULFILLED: "text-success",
    TEMPORARY_VIOLATION: "text-warning",
    PERMANENT_VIOLATION: "text-danger",
} satisfies Record<ConstraintStatus, string>;

const noConstraints: Constraint[] = [];

const formatPayload = (payload?: Record<string, string>) =>
    Object.entries(payload ?? {})
        .map(([k, v]) => `${k}=${v}`)
        .join(", ");

export default function Timeline() {
    const { data: trace = [] } = useQuery<TraceEvent[]>({
        queryKey: ["esper", "trace"],
        queryFn: () => api.get("esper/trace").json(),
        refetchInterval: 1000,
    });

    const { data: logs = [] } = useQuery<ExecutionLog[]>({
        queryKey: ["esper", "execution-logs"],
        queryFn: () => api.get("esper/execution-logs").json(),
        refetchInterval: 1000,
    });

    const { data: constraints = noConstraints, dataUpdatedAt } = useQuery<Constraint[]>({
        queryKey: ["constraints"],
        queryFn: () => api.get("constraints").json(),
        refetchInterval: 1000,
    });

    // Filled by the signal panel; signals are not part of the backend trace
    const { data: signalLog = [] } = useQuery<SignalLogEntry[]>({
        queryKey: ["local", "signal-log"],
        queryFn: () => [],
        initialData: [],
        staleTime: Infinity,
    });

    // The backend keeps no status history, so changes are recorded while polling.
    // Compared during render: React Query keeps the array reference while nothing changed
    const [statusChanges, setStatusChanges] = useState<Entry[]>([]);
    const [prevConstraints, setPrevConstraints] = useState(constraints);

    if (constraints !== prevConstraints) {
        const before = new Map(prevConstraints.map((c) => [c.name, c.status]));

        const changes = constraints.flatMap((c): Entry[] =>
            before.has(c.name) && before.get(c.name) !== c.status
                ? [{ kind: "status", timestamp: dataUpdatedAt, title: c.name, status: c.status }]
                : [],
        );

        setPrevConstraints(constraints);
        setStatusChanges(constraints.length === 0 ? [] : [...statusChanges, ...changes]);
    }

    const entries: Entry[] = [
        ...trace.map((e): Entry => ({
            kind: "task",
            timestamp: e.timestamp,
            title: e.eventType,
            detail: formatPayload(e.payload),
        })),
        ...signalLog.map((s): Entry => ({
            kind: "signal",
            timestamp: s.timestamp,
            title: s.name,
            detail: formatPayload(s.payload),
        })),
        ...logs
            .filter((l) => l.type === "START")
            .map((l): Entry => ({ kind: "auto", timestamp: l.timestamp, title: l.message ?? "" })),
        ...statusChanges,
    ].sort((a, b) => b.timestamp - a.timestamp);

    return (
        <Card className="lg:flex-1 lg:min-h-0">
            <Card.Header>
                <Card.Title>Timeline</Card.Title>
            </Card.Header>
            <Card.Content className="lg:flex-1 lg:min-h-0">
                <ScrollShadow className="h-80 lg:h-full overflow-auto">
                    {entries.length === 0 ? (
                        <EmptyState className="py-6 text-center">No events yet</EmptyState>
                    ) : (
                        <ol className="relative space-y-2 before:absolute before:left-[3px] before:top-1 before:bottom-1 before:w-px before:bg-divider">
                            {entries.map((e, i) => (
                                <li
                                    key={`${e.kind}-${e.timestamp}-${e.title}-${i}`}
                                    className="relative flex gap-3 pl-0"
                                >
                                    <span
                                        className={`mt-1.5 h-[7px] w-[7px] shrink-0 rounded-full ring-2 ring-background ${kindStyle[e.kind].dot}`}
                                    />
                                    <div className="min-w-0 flex-1 text-xs leading-snug">
                                        <div className="flex items-baseline justify-between gap-2">
                                            <span className="truncate">
                                                <span className="font-mono font-medium">
                                                    {e.title}
                                                </span>
                                                <span className="ml-1.5 text-[10px] text-default-400">
                                                    {kindStyle[e.kind].label}
                                                </span>
                                            </span>
                                            <span className="shrink-0 text-[10px] text-default-400 tabular-nums">
                                                {formatTimeStr(e.timestamp)}
                                            </span>
                                        </div>
                                        {e.status && (
                                            <div
                                                className={`font-mono text-[11px] ${statusText[e.status]}`}
                                            >
                                                → {e.status}
                                            </div>
                                        )}
                                        {e.detail && (
                                            <div className="font-mono text-[11px] break-all text-default-500">
                                                {e.detail}
                                            </div>
                                        )}
                                    </div>
                                </li>
                            ))}
                        </ol>
                    )}
                </ScrollShadow>
            </Card.Content>
        </Card>
    );
}
