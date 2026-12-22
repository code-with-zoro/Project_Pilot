package com.projectpilot.services;

import com.projectpilot.dtos.request.Analysis.Work;
import com.projectpilot.repositories.AnalysisRepository;
import com.projectpilot.repositories.AnalysisRepository.Kind;
import com.projectpilot.exceptions.custom.ApiException;
import org.springframework.http.HttpStatus;

public final class ExecutionGuard implements AutoCloseable {
    private static final ThreadLocal<ExecutionGuard> CURRENT=new ThreadLocal<>();
    private final AnalysisRepository jobs;
    private final Work work;
    private final Kind kind;
    private final Thread timer;
    private volatile boolean lost;

    public ExecutionGuard(AnalysisRepository jobs,Kind kind,Work work) {
        this.jobs=jobs;
        this.work=work;
        this.kind=kind;
        CURRENT.set(this);
        timer=Thread.startVirtualThread(()->{
            try {
                while(true) {
                    Thread.sleep(15000);
                    if(!jobs.renew(kind,work)) break;
                }
            } catch(InterruptedException ex) { return; }
            catch(RuntimeException ex) { lost=true; }
            lost=true;
        });
    }
    public static void check() {
        var g=CURRENT.get();
        if(g!=null && (g.lost || !g.jobs.owns(g.kind,g.work))) throw new ApiException(HttpStatus.CONFLICT);
    }
    @Override public void close() {
        timer.interrupt();
        CURRENT.remove();
    }
}
