"use client";

import {
    toast,
    Button,
    Description,
    Disclosure,
    FieldError,
    Fieldset,
    Header,
    Input,
    Label,
    ListBox,
    NumberField,
    Select,
    Separator,
    Spinner,
    Switch,
    TextField,
    ToggleButton,
    ToggleButtonGroup,
} from "@heroui/react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { api } from "@/lib/api";
import type { ConstraintRequest, EventKind } from "@/lib/types";

const singleEventConstraints = ["existence", "notexistence"];

function EventTypeToggle({
    value,
    onChange,
    disabled = false,
}: {
    value: EventKind;
    onChange: (v: EventKind) => void;
    disabled?: boolean;
}) {
    return (
        <ToggleButtonGroup
            isDisabled={disabled}
            selectedKeys={[value]}
            onSelectionChange={(keys) => {
                const v = Array.from(keys)[0];

                if (v === "signal" || v === "task") onChange(v);
            }}
            className="mt-6 shrink-0"
        >
            <ToggleButton id="signal" className="text-xs h-8">
                Signal
            </ToggleButton>
            <ToggleButton id="task" className="text-xs h-8">
                Task
            </ToggleButton>
        </ToggleButtonGroup>
    );
}

const operators = ["=", "!=", ">", "<", ">=", "<="];

function OperatorSelect({
    value,
    onChange,
}: {
    value: string | null;
    onChange: (op: string) => void;
}) {
    return (
        <Select
            variant="secondary"
            placeholder="op"
            selectedKey={value}
            onSelectionChange={(k) => onChange(k as string)}
        >
            <Label>Operator</Label>
            <Select.Trigger>
                <Select.Value />
                <Select.Indicator />
            </Select.Trigger>
            <Select.Popover>
                <ListBox>
                    {operators.map((op) => (
                        <ListBox.Item key={op} id={op}>
                            {op}
                        </ListBox.Item>
                    ))}
                </ListBox>
            </Select.Popover>
        </Select>
    );
}

function SecondsField({
    label,
    description,
    value,
    onChange,
}: {
    label: string;
    description?: string;
    value: string;
    onChange: (seconds: string) => void;
}) {
    return (
        <NumberField
            variant="secondary"
            minValue={1}
            value={value ? Number(value) : NaN}
            onChange={(v) => onChange(Number.isNaN(v) ? "" : String(v))}
        >
            <Label>{label}</Label>
            <NumberField.Group>
                <NumberField.Input />
            </NumberField.Group>
            {description && <Description>{description}</Description>}
        </NumberField>
    );
}

function ConditionRow({
    legend,
    param,
    onParam,
    operator,
    onOperator,
    value,
    onValue,
    seconds,
    onSeconds,
}: {
    legend: string;
    param: string;
    onParam: (v: string) => void;
    operator: string | null;
    onOperator: (v: string) => void;
    value: string;
    onValue: (v: string) => void;
    seconds: string;
    onSeconds: (v: string) => void;
}) {
    return (
        <Fieldset className="grow-0 basis-auto gap-3">
            <Fieldset.Legend className="text-xs font-semibold uppercase tracking-wide text-default-500">
                {legend}
            </Fieldset.Legend>
            <div className="grid grid-cols-[minmax(0,1fr)_5.5rem_minmax(0,1fr)_6.5rem] gap-2 items-start">
                <TextField value={param} onChange={onParam}>
                    <Label>Param</Label>
                    <Input variant="secondary" placeholder="temp" />
                </TextField>
                <OperatorSelect value={operator} onChange={onOperator} />
                <TextField value={value} onChange={onValue}>
                    <Label>Value</Label>
                    <Input variant="secondary" placeholder="80" />
                </TextField>
                <SecondsField label="Holds for (s)" value={seconds} onChange={onSeconds} />
            </div>
        </Fieldset>
    );
}

export default function ConstraintQuickCreate({ onCreated }: { onCreated?: () => void }) {
    const queryClient = useQueryClient();
    const [constraintType, setConstraintType] = useState<string | null>(null);
    const [name, setName] = useState("");
    const [activationEvent, setActivationEvent] = useState("");
    const [activationEventType, setActivationEventType] = useState<EventKind>("task");
    const [targetEvent, setTargetEvent] = useState("");
    const [targetEventType, setTargetEventType] = useState<EventKind>("task");
    const [withinPeriod, setWithinPeriod] = useState("");

    const [actParam, setActParam] = useState("");
    const [actOperator, setActOperator] = useState<string | null>(null);
    const [actValue, setActValue] = useState("");
    const [tgtParam, setTgtParam] = useState("");
    const [tgtOperator, setTgtOperator] = useState<string | null>(null);
    const [tgtValue, setTgtValue] = useState("");
    const [actTimer, setActTimer] = useState("");
    const [tgtTimer, setTgtTimer] = useState("");
    const [corrActParam, setCorrActParam] = useState("");
    const [corrOperator, setCorrOperator] = useState<string | null>(null);
    const [corrTgtParam, setCorrTgtParam] = useState("");
    const [autoExecute, setAutoExecute] = useState(false);
    const [autoExecutePayload, setAutoExecutePayload] = useState("");
    const [showErrors, setShowErrors] = useState(false);

    const createConstraintMutation = useMutation({
        mutationFn: async (payload: ConstraintRequest) => {
            return await api.post(`constraints/${(constraintType as string).toLowerCase()}`, {
                json: payload,
            });
        },
        onSuccess: () => {
            toast.success("Constraint Created", {
                description: `Constraint "${name}" created`,
            });
            queryClient.invalidateQueries({ queryKey: ["constraints"] });
            queryClient.invalidateQueries({ queryKey: ["analysis"] });
            onCreated?.();
        },
        onError: (error: any) => {
            toast.danger("Creation Failed", {
                description: error.message,
            });
        },
    });

    const handleCreate = () => {
        if (!constraintType || Object.values(missing).some(Boolean)) {
            setShowErrors(true);

            return;
        }

        const isSingleEvent = singleEventConstraints.includes(constraintType);

        const payload: ConstraintRequest = {
            name: name.trim(),
            activationEvent: isSingleEvent ? null : activationEvent.trim(),
            activationEventType: isSingleEvent ? null : activationEventType,
            targetEvent: isSingleEvent ? activationEvent.trim() : targetEvent.trim(),
            targetEventType: isSingleEvent ? activationEventType : targetEventType,
            withinPeriod: withinPeriod ? parseInt(withinPeriod, 10) : null,
            autoExecute: isSingleEvent ? false : autoExecute,
            autoExecutePayload: (isSingleEvent ? false : autoExecute)
                ? autoExecutePayload.trim()
                : null,
        };

        if (actParam.trim() && actOperator && actValue.trim()) {
            const cond = {
                param: actParam.trim(),
                operator: actOperator,
                value: actValue.trim(),
                timer: actTimer ? parseInt(actTimer, 10) : undefined,
            };

            if (isSingleEvent) {
                payload.targetCondition = cond;
            } else {
                payload.activationCondition = cond;
            }
        }

        if (!isSingleEvent && tgtParam.trim() && tgtOperator && tgtValue.trim()) {
            payload.targetCondition = {
                param: tgtParam.trim(),
                operator: tgtOperator,
                value: tgtValue.trim(),
                timer: tgtTimer ? parseInt(tgtTimer, 10) : undefined,
            };
        }

        if (!isSingleEvent && corrActParam.trim() && corrOperator && corrTgtParam.trim()) {
            payload.correlationCondition = {
                activationParam: corrActParam.trim(),
                operator: corrOperator,
                targetParam: corrTgtParam.trim(),
            };
        }

        createConstraintMutation.mutate(payload);
    };

    const needsTarget = constraintType && !singleEventConstraints.includes(constraintType);

    // Shown only after the first create attempt, so an empty form does not start out red
    const missing = {
        type: !constraintType,
        name: !name.trim(),
        activation: !activationEvent.trim(),
        target: Boolean(needsTarget) && !targetEvent.trim(),
    };

    const invalid = (field: keyof typeof missing) => showErrors && missing[field];

    const preview = (() => {
        if (!constraintType || !name || !activationEvent) return null;

        const type = constraintType.toUpperCase();
        const ct = withinPeriod ? `[0,${withinPeriod}]` : "";

        const fmtCond = (p: string, op: string | null, v: string) =>
            p && op && v ? `[${p} ${op} ${v}]` : "";

        const fmtETimer = (t: string) => (t ? `[0,${t}]` : "");
        const actInner = `${activationEvent}${fmtCond(actParam, actOperator, actValue)}${fmtETimer(actTimer)}`;
        const act = activationEventType === "task" ? `dis(${actInner})` : actInner;

        if (singleEventConstraints.includes(constraintType)) return `${type}${ct}(${act})`;

        const tgtInner = `${targetEvent || "?"}${fmtCond(tgtParam, tgtOperator, tgtValue)}${fmtETimer(tgtTimer)}`;

        const tgt =
            targetEventType === "task" ? `${autoExecute ? "auto" : "dis"}(${tgtInner})` : tgtInner;

        const corr =
            corrActParam && corrOperator && corrTgtParam
                ? ` [a.${corrActParam} ${corrOperator} b.${corrTgtParam}]`
                : "";

        return `${type}${ct}(${act}, ${tgt})${corr}`;
    })();

    return (
        <div className="flex-1 flex flex-col gap-5">
            <Fieldset className="grow-0 basis-auto gap-3">
                <Fieldset.Legend className="text-xs font-semibold uppercase tracking-wide text-default-500">
                    Constraint
                </Fieldset.Legend>
                <div className="grid grid-cols-2 gap-3">
                    <Select
                        variant="secondary"
                        placeholder="Choose a template"
                        selectedKey={constraintType}
                        onSelectionChange={(k) => setConstraintType(k as string)}
                        isRequired
                        isInvalid={invalid("type")}
                    >
                        <Label>Type</Label>
                        <Select.Trigger>
                            <Select.Value className="text-xs font-mono" />
                            <Select.Indicator />
                        </Select.Trigger>
                        <Select.Popover>
                            <ListBox>
                                <ListBox.Section>
                                    <Header>Existence</Header>
                                    <ListBox.Item id="existence">Existence</ListBox.Item>
                                    <ListBox.Item id="notexistence">NotExistence</ListBox.Item>
                                </ListBox.Section>
                                <Separator />
                                <ListBox.Section>
                                    <Header>Relation</Header>
                                    <ListBox.Item id="response">Response</ListBox.Item>
                                    <ListBox.Item id="alternateresponse">
                                        AlternateResponse
                                    </ListBox.Item>
                                    <ListBox.Item id="chainresponse">ChainResponse</ListBox.Item>
                                    <ListBox.Item id="precedence">Precedence</ListBox.Item>
                                    <ListBox.Item id="alternateprecedence">
                                        AlternatePrecedence
                                    </ListBox.Item>
                                    <ListBox.Item id="chainprecedence">
                                        ChainPrecedence
                                    </ListBox.Item>
                                    <ListBox.Item id="respondedexistence">
                                        RespondedExist
                                    </ListBox.Item>
                                </ListBox.Section>
                                <Separator />
                                <ListBox.Section>
                                    <Header>Negative</Header>
                                    <ListBox.Item id="notresponse">NotResponse</ListBox.Item>
                                    <ListBox.Item id="notprecedence">NotPrecedence</ListBox.Item>
                                </ListBox.Section>
                            </ListBox>
                        </Select.Popover>
                        <FieldError>Choose a constraint template</FieldError>
                    </Select>
                    <TextField
                        value={name}
                        onChange={setName}
                        isRequired
                        isInvalid={invalid("name")}
                    >
                        <Label>Name</Label>
                        <Input variant="secondary" placeholder="e.g. InspectBeforeShip" />
                        <FieldError>Give the constraint a name</FieldError>
                    </TextField>
                </div>
            </Fieldset>

            <Fieldset className="grow-0 basis-auto gap-3">
                <Fieldset.Legend className="text-xs font-semibold uppercase tracking-wide text-default-500">
                    Events
                </Fieldset.Legend>
                <div className="space-y-3">
                    <div className="flex gap-2 items-start">
                        <TextField
                            value={activationEvent}
                            onChange={setActivationEvent}
                            isRequired
                            isInvalid={invalid("activation")}
                            className="flex-1"
                        >
                            <Label>{needsTarget ? "Activation" : "Event"}</Label>
                            <Input variant="secondary" placeholder="e.g. Order" />
                            <FieldError>Name the event that activates the constraint</FieldError>
                        </TextField>
                        <EventTypeToggle
                            value={activationEventType}
                            onChange={setActivationEventType}
                        />
                    </div>
                    {needsTarget && (
                        <div className="flex gap-2 items-start">
                            <TextField
                                value={targetEvent}
                                onChange={setTargetEvent}
                                isRequired
                                isInvalid={invalid("target")}
                                className="flex-1"
                            >
                                <Label>Target</Label>
                                <Input variant="secondary" placeholder="e.g. Ship" />
                                <FieldError>Name the event that answers the activation</FieldError>
                            </TextField>
                            <EventTypeToggle
                                value={targetEventType}
                                onChange={setTargetEventType}
                            />
                        </div>
                    )}
                    <SecondsField
                        label="Deadline (s)"
                        description="Optional. The constraint must be satisfied within this time."
                        value={withinPeriod}
                        onChange={setWithinPeriod}
                    />
                </div>
            </Fieldset>

            {needsTarget && (
                <div className="space-y-3">
                    <Switch isSelected={autoExecute} onChange={setAutoExecute}>
                        <Switch.Content>
                            <Switch.Control>
                                <Switch.Thumb />
                            </Switch.Control>
                            <Label>Auto-execute</Label>
                        </Switch.Content>
                        <Description>
                            The system runs the target task itself once the activation fires.
                        </Description>
                    </Switch>
                    {autoExecute && (
                        <TextField value={autoExecutePayload} onChange={setAutoExecutePayload}>
                            <Label>Auto payload</Label>
                            <Input
                                variant="secondary"
                                placeholder="temp=${temp}, user=3"
                                className="font-mono text-xs"
                            />
                            <Description>
                                {"${param} copies a value from the activation event."}
                            </Description>
                        </TextField>
                    )}
                </div>
            )}

            <Disclosure>
                <Disclosure.Heading>
                    <Disclosure.Trigger className="flex w-full items-center justify-between text-sm font-medium">
                        Conditions & correlation
                        <Disclosure.Indicator />
                    </Disclosure.Trigger>
                </Disclosure.Heading>
                <Disclosure.Content className="transition-none">
                    <Disclosure.Body className="space-y-4 pt-2">
                        <ConditionRow
                            legend={needsTarget ? "Activation condition" : "Event condition"}
                            param={actParam}
                            onParam={setActParam}
                            operator={actOperator}
                            onOperator={setActOperator}
                            value={actValue}
                            onValue={setActValue}
                            seconds={actTimer}
                            onSeconds={setActTimer}
                        />
                        {needsTarget && (
                            <>
                                <ConditionRow
                                    legend="Target condition"
                                    param={tgtParam}
                                    onParam={setTgtParam}
                                    operator={tgtOperator}
                                    onOperator={setTgtOperator}
                                    value={tgtValue}
                                    onValue={setTgtValue}
                                    seconds={tgtTimer}
                                    onSeconds={setTgtTimer}
                                />
                                <Fieldset className="grow-0 basis-auto gap-3">
                                    <Fieldset.Legend className="text-xs font-semibold uppercase tracking-wide text-default-500">
                                        Correlation
                                    </Fieldset.Legend>
                                    <div className="grid grid-cols-[minmax(0,1fr)_5.5rem_minmax(0,1fr)] gap-2 items-start">
                                        <TextField value={corrActParam} onChange={setCorrActParam}>
                                            <Label>Activation param</Label>
                                            <Input variant="secondary" placeholder="orderId" />
                                        </TextField>
                                        <OperatorSelect
                                            value={corrOperator}
                                            onChange={setCorrOperator}
                                        />
                                        <TextField value={corrTgtParam} onChange={setCorrTgtParam}>
                                            <Label>Target param</Label>
                                            <Input variant="secondary" placeholder="orderId" />
                                        </TextField>
                                    </div>
                                </Fieldset>
                            </>
                        )}
                    </Disclosure.Body>
                </Disclosure.Content>
            </Disclosure>

            {preview && (
                <div className="text-xs font-mono text-default-500 dark:text-default-400 bg-default-50 rounded px-2.5 py-1.5 border border-divider leading-relaxed overflow-x-auto">
                    {preview}
                </div>
            )}

            <div className="sticky bottom-0 mt-auto flex gap-2 bg-overlay pt-3 pb-1">
                <Button
                    variant="primary"
                    isPending={createConstraintMutation.isPending}
                    onPress={handleCreate}
                    className="flex-1 font-medium"
                >
                    {({ isPending }) => (
                        <>
                            {isPending && <Spinner color="current" size="sm" />}
                            Create Constraint
                        </>
                    )}
                </Button>
            </div>
        </div>
    );
}
