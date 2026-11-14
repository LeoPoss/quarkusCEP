"use client";

import { toast, Button, Card, EmptyState, InputGroup, Skeleton, Spinner } from "@heroui/react";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { api } from "@/lib/api";
import type { Constraint } from "@/lib/types";

interface TaskAnalysis {
    task: string;
    isUnsafe: boolean;
    unsafeConditions?: Record<string, string>;
    violatedBy?: string[];
}

const fetchTasks = async (candidatePayload: Record<string, string>): Promise<TaskAnalysis[]> => {
    return await api.get("analysis/allowed-tasks", { searchParams: candidatePayload }).json();
};

// Payload params a task is tested on: its conditions and correlation params
function taskParams(constraints: Constraint[]) {
    const params: Record<string, Set<string>> = {};

    const add = (event: Constraint["activationEvent"], param?: string) => {
        if (event?.type === "TASK" && param) (params[event.name] ??= new Set()).add(param);
    };

    for (const c of constraints) {
        add(c.activationEvent, c.activationCondition?.param);
        add(c.targetEvent, c.targetCondition?.param);
        add(c.activationEvent, c.correlationCondition?.activationParam);
        add(c.targetEvent, c.correlationCondition?.targetParam);
    }

    return params;
}

// NOT_* constraints block once their condition held (for good, unless windowed), the others until it holds
function blockVerb(c?: Constraint) {
    if (c?.type === "NOT_EXISTENCE") return "blocked when";
    if (c?.type === "NOT_RESPONSE" || c?.type === "NOT_PRECEDENCE") {
        return c.withinPeriod
            ? `can't be executed within ${c.withinPeriod}s after`
            : "can never be executed after";
    }

    return "needs";
}

export default function TaskList() {
    const queryClient = useQueryClient();
    const [taskPayloads, setTaskPayloads] = useState<Record<string, Record<string, string>>>({});

    const { data: constraints = [] } = useQuery<Constraint[]>({
        queryKey: ["constraints"],
        queryFn: () => api.get("constraints").json(),
        refetchInterval: 1000,
    });

    const params = taskParams(constraints);

    const toPayload = (fields: Record<string, string>) =>
        Object.fromEntries(
            Object.entries(fields)
                .filter(([, v]) => v.trim())
                .map(([k, v]) => [k, v.trim()]),
        );

    const candidatePayload = toPayload(Object.assign({}, ...Object.values(taskPayloads)));

    const {
        data: tasks = [],
        isLoading: loadingTasks,
        error: tasksError,
    } = useQuery<TaskAnalysis[]>({
        queryKey: ["analysis", "allowed-tasks", candidatePayload],
        queryFn: () => fetchTasks(candidatePayload),
        placeholderData: keepPreviousData,
        refetchInterval: 1000,
    });

    const executeTaskMutation = useMutation({
        mutationFn: async ({
            taskName,
            payload,
        }: {
            taskName: string;
            payload?: Record<string, string>;
        }) => {
            return await api.post("esper/event", {
                json: { eventType: taskName, payload },
            });
        },
        onSuccess: (_, { taskName }) => {
            toast.success("Executed", {
                description: taskName,
            });
            queryClient.invalidateQueries({ queryKey: ["esper"] });
            queryClient.invalidateQueries({ queryKey: ["analysis"] });
        },
        onError: (error: any) => {
            toast.danger("Failed", {
                description: error.message,
            });
        },
    });

    const handleExecute = (taskName: string) => {
        const payload = toPayload(taskPayloads[taskName] ?? {});
        // Cleared on submit: clearing on success would wipe input typed while the request runs
        setTaskPayloads((prev) => {
            const next = { ...prev };
            delete next[taskName];

            return next;
        });
        executeTaskMutation.mutate({
            taskName,
            payload: Object.keys(payload).length > 0 ? payload : undefined,
        });
    };

    const setField = (taskName: string, param: string, value: string) =>
        setTaskPayloads((prev) => ({ ...prev, [taskName]: { ...prev[taskName], [param]: value } }));

    if (loadingTasks) {
        return (
            <Card>
                <Card.Content className="space-y-2">
                    {[0, 1, 2].map((i) => (
                        <Skeleton key={i} className="h-12 rounded-lg" />
                    ))}
                </Card.Content>
            </Card>
        );
    }

    if (tasksError) {
        return (
            <Card>
                <Card.Content className="text-danger">Error: {tasksError.message}</Card.Content>
            </Card>
        );
    }

    const uniqueTasks = Array.from(new Set(tasks.map((t) => t.task))).sort();

    const getRequirements = (taskName: string) =>
        tasks
            .filter((t) => t.task === taskName && t.isUnsafe)
            .flatMap((t) => {
                const constraint = t.violatedBy?.[0] ?? "unknown";
                const conditions = Object.entries(t.unsafeConditions ?? {});
                const verb = blockVerb(constraints.find((c) => c.name === constraint));

                return conditions.length > 0
                    ? conditions.map(([param, detail]) => ({
                          text: `${verb} ${param} ${detail}`,
                          constraint,
                      }))
                    : [{ text: "would violate", constraint }];
            });

    return (
        <Card className="lg:h-full">
            <Card.Header>
                <div className="flex items-center justify-between w-full">
                    <Card.Title>My Tasks</Card.Title>
                    <span className="text-xs text-default-500 font-mono">{uniqueTasks.length}</span>
                </div>
            </Card.Header>
            <Card.Content className="space-y-4 lg:flex-1 lg:min-h-0 overflow-auto">
                {uniqueTasks.length === 0 && (
                    <EmptyState className="py-6 text-center">
                        No tasks yet. Tasks appear once a constraint mentions them.
                    </EmptyState>
                )}
                {[true, false].map((ready) => {
                    const group = uniqueTasks.filter(
                        (t) => (getRequirements(t).length === 0) === ready,
                    );

                    if (group.length === 0) return null;

                    return (
                        <section key={String(ready)} className="space-y-2">
                            {!ready && (
                                <h3 className="text-xs font-medium text-default-500 uppercase tracking-wide">
                                    Blocked <span className="font-mono">{group.length}</span>
                                </h3>
                            )}
                            {group.map((taskName) => (
                                <div
                                    key={taskName}
                                    data-testid={`task-${taskName}`}
                                    data-state={ready ? "todo" : "blocked"}
                                    className={`rounded-lg border px-4 py-3 space-y-2 ${ready ? "border-divider" : "border-divider bg-default-50 opacity-80"}`}
                                >
                                    <div className="flex items-center gap-3">
                                        <span className="font-mono font-medium text-foreground">
                                            {taskName}
                                        </span>
                                        {ready && (
                                            <div className="ml-auto flex items-center gap-2">
                                                {[...(params[taskName] ?? [])].map((param) => (
                                                    <InputGroup
                                                        key={param}
                                                        variant="secondary"
                                                        className="w-44"
                                                    >
                                                        <InputGroup.Prefix className="font-mono text-xs">
                                                            {param}
                                                        </InputGroup.Prefix>
                                                        <InputGroup.Input
                                                            aria-label={param}
                                                            className="font-mono"
                                                            value={
                                                                taskPayloads[taskName]?.[param] ??
                                                                ""
                                                            }
                                                            onChange={(e) =>
                                                                setField(
                                                                    taskName,
                                                                    param,
                                                                    e.target.value,
                                                                )
                                                            }
                                                        />
                                                    </InputGroup>
                                                ))}
                                                <Button
                                                    size="sm"
                                                    variant="primary"
                                                    isPending={
                                                        executeTaskMutation.isPending &&
                                                        executeTaskMutation.variables?.taskName ===
                                                            taskName
                                                    }
                                                    onPress={() => handleExecute(taskName)}
                                                >
                                                    {({ isPending }) => (
                                                        <>
                                                            {isPending && (
                                                                <Spinner
                                                                    color="current"
                                                                    size="sm"
                                                                />
                                                            )}
                                                            Complete Task
                                                        </>
                                                    )}
                                                </Button>
                                            </div>
                                        )}
                                    </div>
                                    {!ready && (
                                        <ul className="text-xs space-y-0.5">
                                            {getRequirements(taskName).map((r, i) => (
                                                <li key={i} className="text-danger">
                                                    <span className="font-mono">{r.text}</span>
                                                    <span className="text-default-500">
                                                        {" "}
                                                        · {r.constraint}
                                                    </span>
                                                </li>
                                            ))}
                                        </ul>
                                    )}
                                </div>
                            ))}
                        </section>
                    );
                })}
            </Card.Content>
        </Card>
    );
}
