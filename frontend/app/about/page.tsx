import { title } from "@/components/primitives";

export default function AboutPage() {
    return (
        <div className="space-y-6">
            <h1 className={title()}>About</h1>
            <p className="leading-relaxed text-default-600">
                One CEP engine (Esper) both abstracts raw events and enacts MP-Declare models.
                Each constraint compiles to Esper queries, so the process runs straight off the
                event stream, with no preprocessing middleware in between.
            </p>

            <p>2026, the authors</p>
        </div>
    );
}
