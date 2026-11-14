import type { ConstraintRequest } from "@/lib/types";

type ConstraintSpec = { type: string; payload: ConstraintRequest };

export interface Scenario {
    id: string;
    name: string;
    description: string;
    constraints: ConstraintSpec[];
}

const task = (activation: string, target: string) => ({
    activationEvent: activation,
    activationEventType: "task" as const,
    targetEvent: target,
    targetEventType: "task" as const,
});

export const scenarios: Scenario[] = [
    {
        id: "cooling",
        name: "Cooling plant",
        description: "Overheating limits, manual and automatic cooling, cool-down before restart",
        constraints: [
            {
                type: "notexistence",
                payload: {
                    name: "PreventOverheating",
                    targetEvent: "Temp",
                    targetEventType: "signal",
                    targetCondition: { param: "temp", operator: ">", value: "90", timer: 10 },
                },
            },
            {
                type: "response",
                payload: {
                    name: "StartCoolingManual",
                    activationEvent: "Temp",
                    activationEventType: "signal",
                    targetEvent: "StartCooling",
                    targetEventType: "task",
                    withinPeriod: 15,
                    activationCondition: { param: "temp", operator: ">", value: "80", timer: 10 },
                    targetCondition: { param: "user", operator: "==", value: "3" },
                },
            },
            {
                type: "response",
                payload: {
                    name: "StartCoolingAuto",
                    activationEvent: "Temp",
                    activationEventType: "signal",
                    targetEvent: "StartCooling",
                    targetEventType: "task",
                    withinPeriod: 20,
                    activationCondition: { param: "temp", operator: ">", value: "80", timer: 10 },
                    targetCondition: { param: "user", operator: "==", value: "3" },
                    autoExecute: true,
                    autoExecutePayload: "temp=${temp}, user=3",
                },
            },
            {
                type: "precedence",
                payload: {
                    name: "BlockRestart",
                    activationEvent: "Temp",
                    activationEventType: "signal",
                    targetEvent: "Restart",
                    targetEventType: "task",
                    activationCondition: { param: "temp", operator: "<", value: "50", timer: 20 },
                },
            },
        ],
    },
    {
        id: "order",
        name: "Order fulfilment",
        description:
            "Every order is inspected, shipping waits for inspection, restart waits for cool-down",
        constraints: [
            {
                type: "response",
                payload: { name: "OrderNeedsInspect", ...task("Order", "Inspect") },
            },
            {
                type: "precedence",
                payload: { name: "InspectBeforeShip", ...task("Inspect", "Ship") },
            },
            {
                type: "precedence",
                payload: {
                    name: "CoolBeforeRestart",
                    activationEvent: "Temp",
                    activationEventType: "signal",
                    targetEvent: "Restart",
                    targetEventType: "task",
                    activationCondition: { param: "temp", operator: "<", value: "50" },
                },
            },
        ],
    },
    {
        id: "deploy",
        name: "Approval & deploy",
        description:
            "Alternating approvals, deploy right after approval, no cancel after deploy, audit required",
        constraints: [
            {
                type: "existence",
                payload: { name: "AuditRequired", targetEvent: "Audit", targetEventType: "task" },
            },
            {
                type: "alternateresponse",
                payload: { name: "AltReqApprove", ...task("Request", "Approve") },
            },
            {
                type: "chainprecedence",
                payload: { name: "ChainApproveDeploy", ...task("Approve", "Deploy") },
            },
            {
                type: "notprecedence",
                payload: { name: "NoCancelAfterDeploy", ...task("Deploy", "Cancel") },
            },
        ],
    },
    {
        id: "autocool",
        name: "Overheat auto-cooling",
        description:
            "Temp above 80 for 3 s makes the system run StartCooling; short spikes are ignored",
        constraints: [
            {
                type: "response",
                payload: {
                    name: "AutoCool",
                    activationEvent: "Temp",
                    activationEventType: "signal",
                    targetEvent: "StartCooling",
                    targetEventType: "task",
                    activationCondition: { param: "temp", operator: ">", value: "80", timer: 3 },
                    autoExecute: true,
                    autoExecutePayload: "temp=${temp}, operator=system",
                },
            },
        ],
    },
    {
        id: "correlation",
        name: "Correlated orders",
        description: "Each order needs a payment with the same orderId",
        constraints: [
            {
                type: "response",
                payload: {
                    name: "PayPerOrder",
                    ...task("Order", "Pay"),
                    correlationCondition: {
                        activationParam: "orderId",
                        operator: "=",
                        targetParam: "orderId",
                    },
                },
            },
        ],
    },
    {
        id: "incident",
        name: "Incident handling",
        description: "Alarm must be acknowledged next, then resolved within 30 s",
        constraints: [
            {
                type: "chainresponse",
                payload: { name: "AckRightAway", ...task("Alarm", "Acknowledge") },
            },
            {
                type: "response",
                payload: { name: "ResolveIn30s", ...task("Acknowledge", "Resolve"), withinPeriod: 30 },
            },
        ],
    },
];
