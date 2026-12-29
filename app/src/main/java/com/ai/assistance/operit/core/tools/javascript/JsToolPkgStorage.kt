package com.ai.assistance.operit.core.tools.javascript

/** 存储门面只处理 JS 值与编辑回调，持久化、并发校验和所有权由宿主完成。 */
internal fun buildToolPkgStorageScript(): String {
    return """
        function __operitCreateBusinessStorage(invoke, unsupported) {
            const request = payload => invoke('storage', payload);
            const own = (v, k) => Object.prototype.hasOwnProperty.call(v, k);
            function clone(value) {
                return JSON.parse(JSON.stringify(value, (key, item) => {
                    if (typeof item === 'number' && !Number.isFinite(item)) throw new TypeError('Non-finite storage number');
                    if (!['string','number','boolean','object'].includes(typeof item)) throw new TypeError('Non-JSON storage value');
                    return item;
                }));
            }
            function sqlValue(value) {
                if (value === null) return {kind:'null'};
                if (typeof value === 'string') return {kind:'text', value};
                if (typeof value === 'bigint' || Number.isSafeInteger(value)) return {kind:'integer', value:String(value)};
                if (Number.isFinite(value) && !Number.isInteger(value)) return {kind:'real', value};
                if (value instanceof Uint8Array) return {kind:'blob', value:Array.from(value)};
                throw new TypeError('Invalid SQLite parameter');
            }
            function statement(s) {
                return {sql:s.sql,params:(s.params || []).map(sqlValue),expectedAffectedRows:s.expectedAffectedRows ?? null};
            }
            function receipt(row) { return {affectedRows:row.affected_rows,lastInsertId:row.last_insert_id}; }
            function mutation(change) {
                const deleted = change.op === 'delete';
                if (!deleted && change.op !== 'put') throw new TypeError('Unknown mutation');
                return {collection:change.collection, key:change.key, deleted, value:deleted ? null : clone(change.value),
                    checkVersion:own(change, 'expectedVersion'), expectedVersion:change.expectedVersion ?? null};
            }
            function preferences(values, edits) {
                const data = Object.assign(Object.create(null), clone(values));
                const view = {contains:key => own(data,key), get:key => data[key], entries:() => Object.entries(data)};
                if (!edits) return view;
                function save(entry) { edits.push(clone(entry)); }
                return Object.assign(view, {
                    set(key,value) { data[key]=clone(value); save({op:'set',key,value}); },
                    remove(key) { delete data[key]; save({op:'remove',key}); },
                    incrementInteger(key,delta) {
                        const current = own(data,key) ? data[key] : 0;
                        if (![current,delta,current+delta].every(Number.isSafeInteger)) throw new TypeError('Expected safe integers');
                        data[key]=current+delta; save({op:'increment_integer',key,delta});
                    },
                    setObjectField(key,field,value) {
                        const before = data[key];
                        if (before !== undefined && (!before || typeof before !== 'object' || Array.isArray(before))) throw new TypeError('Expected object');
                        data[key]=Object.assign(Object.create(null),before,{[field]:clone(value)});
                        save({op:'set_object_field',key,field,value});
                    }
                });
            }
            async function open(kind, options) {
                if (!options || typeof options.path !== 'string' || !options.path) throw new TypeError('Storage path required');
                const prefs = kind === 'preferences';
                const opening = {op:prefs ? 'open_preferences' : 'open',path:options.path,kind,merge:options.merge ?? null};
                const info = await request(opening);
                let closed = false;
                async function send(op, data={}) {
                    if (closed) throw new Error('Storage handle closed');
                    return request({...data, op, handle:info.handle});
                }
                const db = {path:info.path, async close() {
                    if (!closed) { closed=true; await request({op:'close',handle:info.handle}); }
                }};
                // 观察者单独持有句柄。停止等待只释放此句柄，不关闭调用方的对象库。
                function observe(collection,key,options={},prepare,project) {
                    if (closed) throw new Error('Storage handle closed');
                    const signal = options.signal;
                    let stopped = !!signal?.aborted, busy = false, after = null, owned, closing;
                    function stop() {
                        stopped = true;
                        signal?.removeEventListener('abort',abort);
                        if (!owned) return Promise.resolve();
                        if (!closing) closing = owned.then(h => request({op:'close',handle:h.handle}));
                        return closing;
                    }
                    function abort() { stop().catch(error => console.error(error)); }
                    if (!stopped) signal?.addEventListener('abort',abort);
                    return {
                        [Symbol.asyncIterator]() { return this; },
                        async return() { await stop(); return {done:true}; },
                        async throw(error) { await stop(); throw error; },
                        async next() {
                            if (stopped) return {done:true};
                            if (busy) throw new Error('Storage observer already waiting');
                            busy=true;
                            try {
                                if (!owned && prepare) await prepare();
                                if (stopped) return {done:true};
                                if (!owned) owned=request(opening);
                                const {handle}=await owned;
                                if (stopped) return {done:true};
                                const entry=await invoke('storage.observe',{handle,collection,key,after});
                                if (stopped) return {done:true};
                                after={version:entry?.version ?? null};
                                return {done:false,value:project ? project(entry) : entry};
                            } catch (error) {
                                if (stopped) return {done:true};
                                await stop(); throw error;
                            } finally { busy=false; }
                        }
                    };
                }
                if (prefs) {
                    let schema=null, started=false, queue=Promise.resolve();
                    function serial(task) {
                        started=true;
                        const result=queue.then(async () => {
                            if (schema) { await send('preferences_schema',{schema}); schema=null; }
                            return task();
                        });
                        queue=result.then(()=>undefined,()=>undefined);
                        return result;
                    }
                    return Object.assign(db, {
                        withSchema(version, steps) {
                            if (closed || started || schema || !Number.isInteger(version) || version<0 || steps.length!==version) throw new Error('Invalid preferences schema');
                            schema=clone({version,steps});return db;
                        },
                        schemaVersion:()=>serial(async () => (await send('preferences_data')).snapshot.schemaVersion),
                        data:()=>serial(async () => preferences((await send('preferences_data')).snapshot.values)),
                        edit: transform => serial(async () => {
                            const {edit}=await send('preferences_begin_edit');
                            const edits=[];
                            try { await transform(preferences(edit.snapshot.values,edits)); }
                            catch (error) { await send('preferences_cancel_edit',{token:edit.token}); throw error; }
                            const result=await send('preferences_finish_edit',{token:edit.token,edits,schemaVersion:edit.snapshot.schemaVersion});
                            return preferences(result.snapshot.values);
                        }),
                        dataFlow(options) {
                            started=true;
                            return observe('__preferences','snapshot',options,()=>serial(()=>send('preferences_data')),
                                entry=>preferences(entry===null ? {} : entry.value.values));
                        }
                    });
                }
                db.query = async (sql,params=[]) => {
                    const result=await send('query',{statement:statement({sql,params})});
                    return result.rows.map(row => {
                        const record=Object.create(null);
                        row.columns.forEach((name,i) => {
                            if (own(record,name)) throw new Error('Duplicate column: '+name);
                            const v=row.values[i];
                            record[name]=v.kind==='null'?null:v.kind==='integer'?BigInt(v.value):v.kind==='blob'?new Uint8Array(v.value):v.value;
                        });
                        return record;
                    });
                };
                if (kind==='sqlite') return Object.assign(db, {
                    async execute(sql,params=[]) { return receipt((await send('execute',{statement:statement({sql,params})})).results[0]); },
                    async transaction(statements,options) {
                        const result=await send('transaction',{statements:statements.map(statement),whenAbsent:options?.whenAbsent ?? null});
                        return result.results.map(receipt);
                    },
                    async defineTable(table) { return {changed:(await send('define_table',{table})).changed}; }
                });
                db.commit = async (changes,guards=[]) => ({version:(await send('commit',{mutations:changes.map(mutation),guards})).version});
                db.changes = async (after,limit=100) => (await send('changes',{after,limit})).page;
                db.collection = collection => {
                    const table = {
                        get:async key => (await send('get',{collection,key})).entry,
                        getMany:async keys => (await send('get_many',{collection,keys})).entries,
                        list:async (after=null,limit=100) => (await send('list',{collection,after,limit})).entries,
                        put:(key,value,options) => db.commit([{...options,op:'put',key,value,collection}]),
                        remove:(key,options) => db.commit([{...options,op:'delete',key,collection}]),
                        watch(key,options) { return observe(collection,key,options); },
                        async edit(key) {
                            const entry=await table.get(key);
                            if (!entry) throw new Error('Missing object: '+key);
                            let expectedVersion=entry.version;
                            const editor={value:entry.value, async flush() {
                                const answer=await table.put(key,editor.value,{expectedVersion});
                                expectedVersion=answer.version;return answer;
                            }};
                            return editor;
                        }
                    };
                    return table;
                };
                return db;
            }
            return {request,objects:{open:opts=>open('objects',opts)},sqlite:{open:opts=>open('sqlite',opts)},dataStore:{open:opts=>open('preferences',opts)}};
        }
    """.trimIndent()
}
