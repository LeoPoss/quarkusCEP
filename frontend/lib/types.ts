export type ConstraintStatus = "INIT" | "FULFILLED" | "TEMPORARY_VIOLATION" | "PERMANENT_VIOLATION";

export type EventKind = "task" | "signal";

export interface ConditionRequest {
    param: string;
    operator: string;
    value: string;
    timer?: number;
}

export interface CorrelationRequest {
    activationParam: string;
    operator: string;
    targetParam: string;
}

/** Body of POST /constraints/{type}. */
export interface ConstraintRequest {
    name: string;
    activationEvent?: string | null;
    activationEventType?: EventKind | null;
    targetEvent: string;
    targetEventType: EventKind;
    withinPeriod?: number | null;
    activationCondition?: ConditionRequest;
    targetCondition?: ConditionRequest;
    correlationCondition?: CorrelationRequest;
    autoExecute?: boolean;
    autoExecutePayload?: string | null;
}

export interface Constraint {
    name: string;
    type: string;
    status: ConstraintStatus;
    withinPeriod?: number;
    activationEvent?: { name: string; type: string };
    targetEvent?: { name: string; type: string };
    activationCondition?: ConditionRequest;
    targetCondition?: ConditionRequest;
    correlationCondition?: CorrelationRequest;
    autoExecute?: boolean;
    eplStatements?: { deploymentId: string; statement: string; type: string }[];
}
