package it.ln.server.gameengine;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import it.ln.commons.Config;
import it.ln.commons.Models.ClientMessage;
import it.ln.server.gameengine.Game.Play;

record GameHandler(TTTServiceImpl service, Game game) implements Runnable {
    @Override
    public void run() {
        try {
            final boolean initialNofiticationFailed = !notifyPlay();
            if (initialNofiticationFailed) {
                fail();
                return;
            }

            while (service.games.containsKey(game.p1.p())) {
                final Play play = nextPlay();
                if (!game.isCurrent(play.p()) || !game.game.isLegal(play.x(), play.y())) {
                    final boolean nofiticationFailed = !notifyPlay();
                    if (nofiticationFailed) {
                        fail();
                        return;
                    }
                    continue;
                }

                game.with(play.x(), play.y(), game.getSymbol(play.p()));

                if (game.checkWin(play.p())) {
                    notifyBoth(
                            game.isCurrent(game.p1.p()) ? ClientMessage.Status.WON : ClientMessage.Status.LOST,
                            game.isCurrent(game.p2.p()) ? ClientMessage.Status.WON : ClientMessage.Status.LOST);
                    return;
                }

                if (game.noMorePlays()) {
                    notifyBoth(ClientMessage.Status.EVEN, ClientMessage.Status.EVEN);
                    return;
                }

                game.switchCurrent();
                final boolean secondNotificationFailed = !notifyPlay();
                if (secondNotificationFailed) {
                    fail();
                    return;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail();
        } catch (ExecutionException | TimeoutException e) {
            fail();
        }
    }

    private Play nextPlay() throws InterruptedException, ExecutionException, TimeoutException {
        final Future<Play> play = service.executor.submit(() -> game.plays.take());
        try {
            return play.get(Config.MOVE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            play.cancel(true);
            throw e;
        }
    }

    private void fail() {
        notifyBoth(ClientMessage.Status.FAILED, ClientMessage.Status.FAILED);
    }

    private void notifyBoth(final ClientMessage first, final ClientMessage second) {
        // Release server state before any remote call; each peer is notified
        // independently so a stalled client cannot delay the other player's result.
        service.removeGame(game);
        service.executor.submit(() -> service.notifyClient(game.p1, first));
        service.executor.submit(() -> service.notifyClient(game.p2, second));
    }

    private boolean notifyPlay() {
        return service.notifyClient(game.current, new ClientMessage.YourTurn(game.game));
    }

}
