"use client";

import { Accordion, Card, EmptyState, Skeleton } from "@heroui/react";
import { useQuery } from "@tanstack/react-query";
import React from "react";
import { api } from "@/lib/api";
import { EplHighlighter } from "@/components/epl-highlighter";
import { CheckCircle, Warning, XCircle, Circle } from "@phosphor-icons/react";
import type { Constraint, ConstraintStatus } from "@/lib/types";

const statusStyles = {
    FULFILLED: "border-l-green-500 bg-green-100 dark:bg-green-900",
    INIT: "border-l-default-300 bg-default-100 dark:bg-default-800",
    TEMPORARY_VIOLATION: "border-l-amber-500 bg-amber-100 dark:bg-amber-900",
    PERMANENT_VIOLATION: "border-l-red-500 bg-red-100 dark:bg-red-900",
} satisfies Record<ConstraintStatus, string>;

const fetchConstraints = async (): Promise<Constraint[]> => {
    return await api.get("constraints").json();
};

export default function ConstraintsList() {
    const {
        data: constraints = [],
        isLoading,
        error,
    } = useQuery<Constraint[]>({
        queryKey: ["constraints"],
        queryFn: fetchConstraints,
        refetchInterval: 1000,
    });

    if (isLoading) {
        return (
            <Card className="lg:h-full">
                <Card.Content className="space-y-2">
                    {[0, 1, 2].map((i) => (
                        <Skeleton key={i} className="h-12 rounded-lg" />
                    ))}
                </Card.Content>
            </Card>
        );
    }

    if (error) {
        return (
            <Card className="h-full">
                <Card.Content className="text-danger text-sm">Error: {error.message}</Card.Content>
            </Card>
        );
    }

    return (
        <Card className="lg:h-full">
            <Card.Header>
                <div className="flex items-center justify-between w-full">
                    <Card.Title>Process Model</Card.Title>
                    <span className="text-xs font-mono opacity-60">{constraints.length}</span>
                </div>
            </Card.Header>
            <Card.Content className="p-0 lg:flex-1 lg:min-h-0 overflow-auto">
                {constraints.length === 0 ? (
                    <EmptyState className="py-8 text-center">
                        No constraints yet. Load a scenario or add one with New Constraint.
                    </EmptyState>
                ) : (
                    <div>
                        <Accordion
                            allowsMultipleExpanded
                            className="px-0 gap-0 divide-y divide-divider"
                        >
                            {constraints.map((c) => (
                                <Accordion.Item
                                    key={c.name}
                                    id={c.name}
                                    className={`px-4 ${statusStyles[c.status] || statusStyles.INIT}`}
                                >
                                    <Accordion.Heading>
                                        <Accordion.Trigger className="py-3">
                                            <div className="flex items-center gap-3 w-full">
                                                <div className="shrink-0">
                                                    {c.status === "FULFILLED" && (
                                                        <CheckCircle
                                                            size={14}
                                                            className="text-green-500"
                                                            weight="fill"
                                                        />
                                                    )}
                                                    {c.status === "TEMPORARY_VIOLATION" && (
                                                        <Warning
                                                            size={14}
                                                            className="text-amber-500"
                                                            weight="fill"
                                                        />
                                                    )}
                                                    {c.status === "PERMANENT_VIOLATION" && (
                                                        <XCircle
                                                            size={14}
                                                            className="text-red-500"
                                                            weight="fill"
                                                        />
                                                    )}
                                                    {(!c.status || c.status === "INIT") && (
                                                        <Circle
                                                            size={14}
                                                            className="text-default-400"
                                                        />
                                                    )}
                                                </div>
                                                <span className="text-xs font-medium font-mono text-foreground">
                                                    {formatConstraintDisplay(c)}
                                                </span>
                                            </div>
                                            <Accordion.Indicator className="text-default-400 text-sm" />
                                        </Accordion.Trigger>
                                    </Accordion.Heading>
                                    <Accordion.Panel>
                                        <Accordion.Body className="pt-0 pb-3">
                                            <div className="space-y-2 pl-2 border-l border-divider ml-1">
                                                <div className="text-[10px]   text-default-500">
                                                    Status:{" "}
                                                    <span className="font-semibold text-foreground">
                                                        {c.status}
                                                    </span>
                                                </div>
                                                {c.eplStatements && c.eplStatements.length > 0 ? (
                                                    <div className="space-y-2">
                                                        {c.eplStatements.map((s, i) => (
                                                            <div key={i}>
                                                                <div className="text-[9px] text-default-400 mb-0.5 font-mono ">
                                                                    {s.type}
                                                                </div>
                                                                <EplHighlighter
                                                                    code={s.statement}
                                                                />
                                                            </div>
                                                        ))}
                                                    </div>
                                                ) : (
                                                    <div className="text-default-400 text-[10px] italic">
                                                        No EPL statements
                                                    </div>
                                                )}
                                            </div>
                                        </Accordion.Body>
                                    </Accordion.Panel>
                                </Accordion.Item>
                            ))}
                        </Accordion>
                    </div>
                )}
            </Card.Content>
        </Card>
    );
}

function formatConstraintDisplay(c?: Constraint): React.ReactNode {
    if (!c) return "";
    const type = c.type.toUpperCase();

    const formatEvent = (
        evtName?: string,
        evtType?: string,
        cond?: { param: string; operator: string; value: string; timer?: number },
        isAuto?: boolean,
    ) => {
        if (!evtName) return <span className="text-default-400">?</span>;

        const name = evtName;

        const condition =
            cond?.param && cond?.operator && cond?.value ? (
                <span className="text-default-600 dark:text-default-400">
                    [{cond.param} {cond.operator} {cond.value}]
                </span>
            ) : null;

        const timer = cond?.timer ? (
            <span className="text-xs align-sub ml-0.5 text-default-500">[0,{cond.timer}]</span>
        ) : null;

        const isTask = evtType?.toLowerCase() === "task";

        if (isTask) {
            return (
                <span className="font-mono">
                    {isAuto ? "auto" : "dis"}({name}
                    {condition}){timer}
                </span>
            );
        }

        return (
            <span className="font-mono">
                {name}
                {condition}
                {timer}
            </span>
        );
    };

    const partA = formatEvent(
        c.activationEvent?.name,
        c.activationEvent?.type,
        c.activationCondition,
    );

    const partB = formatEvent(
        c.targetEvent?.name,
        c.targetEvent?.type,
        c.targetCondition,
        c.autoExecute,
    );

    const constraintTimer = c.withinPeriod ? (
        <span className="text-xs align-sub ml-0.5 text-default-500">[0,{c.withinPeriod}]</span>
    ) : null;

    if (["EXISTENCE", "NOTEXISTENCE", "NOT_EXISTENCE"].includes(type)) {
        const subject = c.targetEvent?.name ? partB : partA;

        return (
            <span>
                {type}
                {constraintTimer}({subject})
            </span>
        );
    }

    const corr = c.correlationCondition;

    const correlation =
        corr?.activationParam && corr?.operator && corr?.targetParam ? (
            <span className="text-default-600 dark:text-default-400 ml-1">
                [a.{corr.activationParam} {corr.operator} b.{corr.targetParam}]
            </span>
        ) : null;

    return (
        <span>
            {type}
            {constraintTimer}({partA}, {partB}){correlation}
        </span>
    );
}
