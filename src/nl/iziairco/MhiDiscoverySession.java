package nl.iziairco;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** UI-thread-owned state for one bounded NSD session. No addresses or names in diagnostics. */
final class MhiDiscoverySession<T> {
    static final long WINDOW_MS=8000L, VERIFY_MS=12000L, RETAIN_MS=10000L;
    static final int MAX_ATTEMPTS=3;
    enum Outcome { COMPLETE_EMPTY, COMPLETE_RESULTS, INCOMPLETE }
    static final class Ticket<T> {
        final String name;
        final T service;
        boolean resolved;
        Ticket(String name,T service){this.name=name;this.service=service;}
    }

    // Older Android NSD permits only one platform resolve at a time, even across a rescan.
    static final class ResolveGate<T> {
        private Ticket<T> active;
        boolean busy(){return active!=null;}
        boolean acquire(Ticket<T> ticket){if(active!=null||ticket==null)return false;active=ticket;return true;}
        boolean release(Ticket<T> ticket){if(active!=ticket||ticket==null)return false;active=null;return true;}
    }

    private final Map<String,String> results;
    private final Map<String,Ticket<T>> active=new LinkedHashMap<>();
    private final Map<String,Integer> attempts=new HashMap<>();
    private final Map<String,Long> losses=new HashMap<>();
    private final ArrayDeque<Ticket<T>> pending=new ArrayDeque<>();
    private Ticket<T> inFlight;
    private boolean started,failed,closed;
    private long lossSequence;
    private int announced,lost,resolutions,failures,rejected;

    MhiDiscoverySession(Map<String,String> results){this.results=results;results.clear();}
    void started(){if(!closed)started=true;}
    void failed(){if(!closed)failed=true;}
    boolean found(String name,T service){
        if(closed||active.containsKey(name))return false;
        announced++;
        losses.remove(name);
        Ticket<T> ticket=new Ticket<>(name,service);
        active.put(name,ticket);
        if(attempts.getOrDefault(name,0)<MAX_ATTEMPTS)pending.add(ticket);
        else failed=true;
        return true;
    }
    long lost(String name){
        if(closed||active.remove(name)==null)return 0;
        lost++;
        long token=++lossSequence;
        losses.put(name,token);
        return token;
    }
    void expire(String name,long token){
        if(!closed&&token!=0&&Long.valueOf(token).equals(losses.get(name))&&!active.containsKey(name)){
            losses.remove(name);
            results.remove(name);
        }
    }
    Ticket<T> next(){
        if(closed||inFlight!=null)return null;
        while(!pending.isEmpty()){
            Ticket<T> ticket=pending.remove();
            if(active.get(ticket.name)!=ticket)continue;
            int n=attempts.getOrDefault(ticket.name,0);
            if(n>=MAX_ATTEMPTS){failed=true;continue;}
            attempts.put(ticket.name,n+1);
            resolutions++;
            return inFlight=ticket;
        }
        return null;
    }
    boolean finish(Ticket<T> ticket,String host,boolean retryable){
        if(closed||inFlight!=ticket)return false;
        inFlight=null;
        if(active.get(ticket.name)!=ticket)return true;
        if(host!=null){
            ticket.resolved=true;
            results.put(ticket.name,host);
        }else if(retryable){
            failures++;
            if(attempts.getOrDefault(ticket.name,0)<MAX_ATTEMPTS){
                // Each actual resolve gets a distinct ticket, including retry of the same advertisement.
                Ticket<T> retry=new Ticket<>(ticket.name,ticket.service);
                active.put(ticket.name,retry);
                pending.add(retry);
            }
            else {failed=true;results.remove(ticket.name);}
        }else{
            rejected++;
            failed=true;
            results.remove(ticket.name);
        }
        return true;
    }
    Outcome outcome(){
        if(closed||!started||failed||inFlight!=null||!pending.isEmpty()
                ||active.values().stream().anyMatch(ticket->!ticket.resolved))return Outcome.INCOMPLETE;
        if(!results.isEmpty())return Outcome.COMPLETE_RESULTS;
        return announced==0?Outcome.COMPLETE_EMPTY:Outcome.INCOMPLETE;
    }
    static boolean allowDaikin(boolean routeCurrent,boolean windowClosed,boolean mhiVerified,Outcome outcome){
        return routeCurrent&&windowClosed&&!mhiVerified&&outcome==Outcome.COMPLETE_EMPTY;
    }
    String summary(){
        return "WF-RAC · NSD summary · started="+started+" · failed="+failed+" · in_flight="+(inFlight!=null)
            +" · pending="+pending.size()+" · announced="+announced+" · lost="+lost+
            " · resolutions="+resolutions+" · failures="+failures+" · rejected="+rejected+" · candidates="+results.size();
    }
    void close(){closed=true;active.clear();pending.clear();losses.clear();inFlight=null;}
}
