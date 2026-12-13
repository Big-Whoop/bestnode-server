import { jsx as _jsx, jsxs as _jsxs } from "react/jsx-runtime";
import { useEffect, useState } from 'react';
import { Panel, Problem, useSubmit } from '@/components/Form';
import { Switch } from '@/components/ui/switch';
import { accountApi } from '@/lib/api';
import { useSession } from '@/lib/session';
/** The site's settings, for admins: whether anyone may register. */
export function SiteSettingsPage() {
    const { account, refresh } = useSession();
    const [open, setOpen] = useState(null);
    const [loadFailure, setLoadFailure] = useState(null);
    const submit = useSubmit();
    useEffect(() => {
        accountApi
            .siteSettings()
            .then((settings) => setOpen(settings.registrationOpen))
            .catch((error) => setLoadFailure(error.message));
    }, []);
    if (account && !account.admin) {
        return (_jsx(Panel, { title: "Site settings", children: _jsx("p", { className: "text-sm", children: "Only admins change the site's settings." }) }));
    }
    return (_jsxs(Panel, { title: "Site settings", children: [_jsx(Problem, { text: loadFailure ?? submit.failure }), open != null && (_jsxs("div", { className: "flex flex-col gap-1", children: [_jsx(Switch, { checked: open, label: "Registration open", onCheckedChange: (checked) => void submit.run(async () => {
                            const saved = await accountApi.saveSiteSettings(checked);
                            setOpen(saved.registrationOpen);
                            await refresh();
                        }) }), _jsx("span", { className: "text-muted-foreground text-xs", children: "When closed, nobody can register and the link is hidden." })] }))] }));
}
