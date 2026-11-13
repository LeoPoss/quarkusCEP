"use client";

import { toast, AlertDialog, Button, useOverlayState, Sheet, Spinner } from "@heroui/react";
import { ArrowCounterClockwise, Plus } from "@phosphor-icons/react";
import { useMutation, useQueryClient } from "@tanstack/react-query";

import { api } from "@/lib/api";

import ConstraintsList from "@/components/constraints-list";
import ConstraintQuickCreate from "@/components/constraint-quick-create";
import ProcessStatusBar from "@/components/process-status-bar";
import ScenarioMenu from "@/components/scenario-menu";
import SignalInjection from "@/components/signal-injection";
import TaskList from "@/components/task-list";
import Timeline from "@/components/timeline";

export default function TasksPage() {
    const queryClient = useQueryClient();
    const createModal = useOverlayState();

    const resetMutation = useMutation({
        mutationFn: async () => {
            return await api.post("esper/reset");
        },
        onSuccess: () => {
            toast.success("Process Reset", {
                description: "Process instance reset",
            });
            queryClient.invalidateQueries();
        },
        onError: (error: any) => {
            toast.danger("Reset Failed", {
                description: error.message,
            });
        },
    });

    return (
        <section className="flex flex-col gap-4 lg:h-[calc(100dvh-8rem)]">
            <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-4">
                    <h1 className="text-xl font-bold text-foreground">Tasklist</h1>
                    <ProcessStatusBar />
                </div>
                <div className="flex items-center gap-2">
                    <Button variant="secondary" size="sm" onPress={createModal.open}>
                        <Plus size={16} />
                        New Constraint
                    </Button>
                    <ScenarioMenu />
                    <AlertDialog>
                        <Button variant="danger-soft" size="sm">
                            <ArrowCounterClockwise size={16} />
                            Reset
                        </Button>
                        <AlertDialog.Backdrop>
                            <AlertDialog.Container size="sm">
                                <AlertDialog.Dialog>
                                    {({ close }) => (
                                        <>
                                            <AlertDialog.Header>
                                                <AlertDialog.Icon status="danger" />
                                                <AlertDialog.Heading>
                                                    Reset Esper Engine?
                                                </AlertDialog.Heading>
                                            </AlertDialog.Header>
                                            <AlertDialog.Body>
                                                Clears trace, constraints and signals, and resets
                                                Esper.
                                            </AlertDialog.Body>
                                            <AlertDialog.Footer>
                                                <Button variant="tertiary" onPress={close}>
                                                    Cancel
                                                </Button>
                                                <Button
                                                    variant="danger"
                                                    isPending={resetMutation.isPending}
                                                    onPress={() =>
                                                        resetMutation.mutate(undefined, {
                                                            onSuccess: close,
                                                        })
                                                    }
                                                >
                                                    {({ isPending }) => (
                                                        <>
                                                            {isPending && (
                                                                <Spinner
                                                                    color="current"
                                                                    size="sm"
                                                                />
                                                            )}
                                                            Reset
                                                        </>
                                                    )}
                                                </Button>
                                            </AlertDialog.Footer>
                                        </>
                                    )}
                                </AlertDialog.Dialog>
                            </AlertDialog.Container>
                        </AlertDialog.Backdrop>
                    </AlertDialog>
                </div>
            </div>

            {/* Process model | worklist | context; fits the viewport on desktop, each column scrolls */}
            <div className="grid grid-cols-1 lg:grid-cols-12 gap-4 lg:flex-1 lg:min-h-0">
                <div className="lg:col-span-3 lg:min-h-0">
                    <ConstraintsList />
                </div>
                <div className="lg:col-span-6 lg:min-h-0">
                    <TaskList />
                </div>
                <div className="lg:col-span-3 flex flex-col gap-4 lg:min-h-0">
                    <SignalInjection />
                    <Timeline />
                </div>
            </div>

            <Sheet isOpen={createModal.isOpen} onOpenChange={createModal.setOpen} placement="right">
                <Sheet.Backdrop>
                    <Sheet.Content className="w-[min(36rem,96vw)]">
                        <Sheet.Dialog>
                            <Sheet.CloseTrigger />
                            <Sheet.Header>
                                <Sheet.Heading>Create Constraint</Sheet.Heading>
                            </Sheet.Header>
                            <Sheet.Body className="flex flex-col overflow-y-auto">
                                <ConstraintQuickCreate onCreated={createModal.close} />
                            </Sheet.Body>
                        </Sheet.Dialog>
                    </Sheet.Content>
                </Sheet.Backdrop>
            </Sheet>
        </section>
    );
}
