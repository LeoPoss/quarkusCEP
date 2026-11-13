"use client";

import { toast, Button, Card, EmptyState, Label, Slider } from "@heroui/react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { api } from "@/lib/api";
import type { Constraint } from "@/lib/types";

export interface SignalLogEntry {
    name: string;
    payload: Record<string, string>;
    timestamp: number;
}

type Condition = { param: string; operator: string; value: string } | undefined;

// Numeric and boolean params that constraints test, per signal, with their thresholds
function signalControls(constraints: Constraint[]) {
    const controls: Record<string, Record<string, { thresholds: number[]; boolean: boolean }>> = {};

    const add = (event: { name: string; type: string } | undefined, cond: Condition) => {
        if (event?.type !== "SIGNAL" || !cond?.param) return;

        const param = ((controls[event.name] ??= {})[cond.param] ??= {
            thresholds: [],
            boolean: false,
        });

        if (/^(true|false)$/i.test(cond.value)) param.boolean = true;
        else if (!isNaN(Number(cond.value)) && !param.thresholds.includes(Number(cond.value)))
            param.thresholds.push(Number(cond.value));
    };

    for (const c of constraints) {
        add(c.activationEvent, c.activationCondition);
        add(c.targetEvent, c.targetCondition);
    }

    return controls;
}

function SignalSlider({
    label,
    thresholds,
    current,
    onSend,
}: {
    label: string;
    thresholds: number[];
    current?: string;
    onSend: (v: string) => void;
}) {
    const lo = Math.min(...thresholds);
    const hi = Math.max(...thresholds);
    const min = Math.min(0, Math.floor(lo - Math.abs(lo) * 0.5));
    const max = Math.max(100, Math.ceil(hi * 1.5));

    const [value, setValue] = useState(
        current !== undefined && !isNaN(Number(current))
            ? Number(current)
            : Math.round((min + max) / 2),
    );

    return (
        <Slider
            minValue={min}
            maxValue={max}
            value={value}
            onChange={(v) => setValue(v as number)}
            onChangeEnd={(v) => onSend(String(v))}
        >
            <Label className="font-mono text-xs">{label}</Label>
            <Slider.Output className="font-mono text-xs tabular-nums" />
            <Slider.Track>
                <Slider.Fill />
                <Slider.Thumb />
            </Slider.Track>
            <Slider.Marks>
                {thresholds.map((t) => (
                    <Slider.Mark key={t} value={t}>
                        {t}
                    </Slider.Mark>
                ))}
            </Slider.Marks>
        </Slider>
    );
}

export default function SignalInjection() {
    const queryClient = useQueryClient();

    const { data: signalStates = {} } = useQuery<Record<string, Record<string, string>>>({
        queryKey: ["esper", "signals"],
        queryFn: async () => await api.get("esper/signals").json(),
        refetchInterval: 1000,
    });

    const { data: constraints = [] } = useQuery<Constraint[]>({
        queryKey: ["constraints"],
        queryFn: async () => await api.get("constraints").json(),
        refetchInterval: 1000,
    });

    const controls = signalControls(constraints);

    const injectSignalMutation = useMutation({
        mutationFn: async (event: { eventType: string; payload?: Record<string, string> }) => {
            return await api.post("esper/event", { json: event });
        },
        onSuccess: (_, event) => {
            queryClient.setQueryData<SignalLogEntry[]>(["local", "signal-log"], (prev = []) => [
                ...prev,
                { name: event.eventType, payload: event.payload ?? {}, timestamp: Date.now() },
            ]);
            queryClient.invalidateQueries({ queryKey: ["esper", "trace"] });
            queryClient.invalidateQueries({ queryKey: ["analysis"] });
            queryClient.invalidateQueries({ queryKey: ["esper", "signals"] });
        },
        onError: (error: any) => {
            toast.danger("Error", {
                description: error.message,
            });
        },
    });

    const send = (name: string, param: string, value: string) =>
        injectSignalMutation.mutate({
            eventType: name,
            payload: { ...signalStates[name], [param]: value },
        });

    return (
        <Card>
            <Card.Header>
                <Card.Title>Signals</Card.Title>
                <Card.Description className="text-xs">
                    Simulated sensors. In production these values stream in from IoT devices.
                </Card.Description>
            </Card.Header>
            <Card.Content className="flex flex-col gap-3">
                {Object.keys(controls).length === 0 && (
                    <EmptyState className="text-center">No signals in the process model</EmptyState>
                )}
                {Object.entries(controls).map(([name, params]) => (
                    <div key={name} className="space-y-1">
                        {Object.entries(params).map(([param, { thresholds, boolean }]) => (
                            <div key={param}>
                                {boolean ? (
                                    <div className="flex items-center gap-2">
                                        <Label className="flex-1 font-mono text-xs">
                                            {name}.{param}
                                        </Label>
                                        {["true", "false"].map((v) => (
                                            <Button
                                                key={v}
                                                size="sm"
                                                variant="secondary"
                                                onPress={() => send(name, param, v)}
                                            >
                                                {v}
                                            </Button>
                                        ))}
                                    </div>
                                ) : (
                                    thresholds.length > 0 && (
                                        <SignalSlider
                                            label={`${name}.${param}`}
                                            thresholds={thresholds}
                                            current={signalStates[name]?.[param]}
                                            onSend={(v) => send(name, param, v)}
                                        />
                                    )
                                )}
                            </div>
                        ))}
                    </div>
                ))}
            </Card.Content>
        </Card>
    );
}
