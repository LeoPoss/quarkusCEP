"use client";

import { Chip, Tooltip } from "@heroui/react";
import { CheckCircle, Warning } from "@phosphor-icons/react";
import { useQuery } from "@tanstack/react-query";
import { api } from "@/lib/api";
import type { Constraint } from "@/lib/types";

interface FinishabilityResponse {
    canFinish: boolean;
    reasons: string[];
}

export default function ProcessStatusBar() {
    const { data: finishability } = useQuery<FinishabilityResponse>({
        queryKey: ["analysis", "finishability"],
        queryFn: () => api.get("analysis/finishability").json(),
        refetchInterval: 1000,
    });

    const { data: constraints = [] } = useQuery<Constraint[]>({
        queryKey: ["constraints"],
        queryFn: () => api.get("constraints").json(),
        refetchInterval: 1000,
    });

    const count = (...statuses: string[]) =>
        constraints.filter((c) => statuses.includes(c.status)).length;

    const canFinish = finishability?.canFinish ?? true;
    const reasons = finishability?.reasons ?? [];

    return (
        <div className="flex items-center gap-3 text-xs">
            <Tooltip isDisabled={reasons.length === 0}>
                <Tooltip.Trigger>
                    <Chip variant="soft" color={canFinish ? "success" : "warning"}>
                        {canFinish ? (
                            <CheckCircle size={14} weight="fill" />
                        ) : (
                            <Warning size={14} weight="fill" />
                        )}
                        {canFinish ? "Process finishable" : "Cannot finish"}
                    </Chip>
                </Tooltip.Trigger>
                <Tooltip.Content placement="bottom">
                    {reasons.map((r, i) => (
                        <div key={i}>{r}</div>
                    ))}
                </Tooltip.Content>
            </Tooltip>
            <span className="hidden sm:inline text-default-500">
                <span className="text-success">{count("FULFILLED")} fulfilled</span>
                {" · "}
                <span className="text-warning">{count("INIT", "TEMPORARY_VIOLATION")} pending</span>
                {" · "}
                <span className="text-danger">{count("PERMANENT_VIOLATION")} violated</span>
            </span>
        </div>
    );
}
