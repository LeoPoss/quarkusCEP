"use client";

import { toast, Button, Dropdown, Label, Description } from "@heroui/react";
import { Play } from "@phosphor-icons/react";
import { useQueryClient } from "@tanstack/react-query";
import { api } from "@/lib/api";
import { scenarios } from "@/lib/scenarios";

export default function ScenarioMenu() {
    const queryClient = useQueryClient();

    const load = async (id: string) => {
        const scenario = scenarios.find((s) => s.id === id)!;

        try {
            await api.post("esper/reset");

            for (const c of scenario.constraints) {
                await api.post(`constraints/${c.type}`, { json: c.payload });
            }

            toast.success("Scenario loaded", { description: scenario.name });
        } catch (error: any) {
            toast.danger("Loading scenario failed", { description: error.message });
        }

        queryClient.invalidateQueries();
    };

    return (
        <Dropdown>
            <Button variant="secondary" size="sm">
                <Play size={16} />
                Scenarios
            </Button>
            <Dropdown.Popover placement="bottom end">
                <Dropdown.Menu aria-label="Scenarios" onAction={(key) => load(key as string)}>
                    {scenarios.map((s) => (
                        <Dropdown.Item key={s.id} id={s.id} textValue={s.name}>
                            <div className="flex flex-col">
                                <Label>{s.name}</Label>
                                <Description>{s.description}</Description>
                            </div>
                        </Dropdown.Item>
                    ))}
                </Dropdown.Menu>
            </Dropdown.Popover>
        </Dropdown>
    );
}
