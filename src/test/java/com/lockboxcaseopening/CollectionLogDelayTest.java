package com.lockboxcaseopening;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.runelite.api.Client;
import net.runelite.api.events.SoundEffectPlayed;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.widgets.Widget;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CollectionLogDelayTest
{
	private static final long SECOND = 1_000_000_000L;

	@Test
	public void delayDefaultsOn()
	{
		assertTrue(new LockboxCaseOpeningConfig() {}.delayCollectionLog());
	}

	@Test
	public void matchesOnlyTheOathplateCollectionLogPopup()
	{
		assertTrue(CollectionLogDelay.matchesPopup("Collection log", "<col=ff981f>New item: Oathplate helm</col>", ItemID.OATHPLATE_HELM));
		assertFalse(CollectionLogDelay.matchesPopup("Combat Task", "New item: Oathplate helm", ItemID.OATHPLATE_HELM));
		assertFalse(CollectionLogDelay.matchesPopup("Collection log", "New item: Oathplate chest", ItemID.OATHPLATE_HELM));
		assertFalse(CollectionLogDelay.matchesPopup("Collection log", "New item: Oathplate shards", 0));
	}

	@Test
	public void holdsDuringARealSpinAndReleasesAtTheReveal()
	{
		ReelAnimation reel = new ReelAnimation(new Random(1), 0, 6, 4);
		assertTrue(CollectionLogDelay.holds(reel, true, 0));
		assertFalse(CollectionLogDelay.holds(reel, false, 0));
		reel.setWinner(new Loot(ItemID.OATHPLATE_HELM, 1, Tier.LEGENDARY), SECOND);
		assertTrue(CollectionLogDelay.holds(reel, true, SECOND));
		assertFalse(CollectionLogDelay.holds(reel, true, 7 * SECOND));
	}

	@Test
	public void pausesTheNativeAlertAndReleasesItOnce()
	{
		AtomicBoolean hidden = new AtomicBoolean();
		AtomicInteger timerPauses = new AtomicInteger();
		AtomicInteger popupRestarts = new AtomicInteger();
		AtomicInteger sounds = new AtomicInteger();
		Widget widget = (Widget) Proxy.newProxyInstance(Widget.class.getClassLoader(), new Class<?>[]{Widget.class},
			(proxy, method, args) ->
			{
				switch (method.getName())
				{
					case "isSelfHidden":
						return hidden.get();
					case "setHidden":
						hidden.set((boolean) args[0]);
						break;
					case "setOnTimerListener":
						timerPauses.incrementAndGet();
						break;
					case "hashCode":
						return System.identityHashCode(proxy);
				}
				return null;
			});
		Client client = (Client) Proxy.newProxyInstance(Client.class.getClassLoader(), new Class<?>[]{Client.class},
			(proxy, method, args) ->
			{
				switch (method.getName())
				{
					case "getVarcStrValue":
						return (int) args[0] == VarClientID.NOTIFICATION_TITLE ? "Collection log" : "New item: Oathplate helm";
					case "getVarcIntValue":
						return 0xff981f;
					case "getWidget":
						int id = (int) args[0];
						return id == InterfaceID.NotificationDisplay.CONTENT || id == InterfaceID.NotificationDisplay.MAIN_TEXT ? widget : null;
					case "runScript":
						popupRestarts.incrementAndGet();
						break;
					case "playSoundEffect":
						sounds.incrementAndGet();
						break;
				}
				return null;
			});
		UnboxController controller = new UnboxController(new Random(1));
		CollectionLogDelay delay = new CollectionLogDelay(client, controller, new LockboxCaseOpeningConfig() {});
		controller.openClicked(Map.of(DropTable.LOCKBOX_ID, 1), 0, 6, 4);
		delay.notificationStarted(SECOND);
		SoundEffectPlayed sound = new SoundEffectPlayed(null);
		sound.setSoundId(10224);
		delay.soundPlayed(sound, SECOND);
		controller.inventoryChanged(Map.of(ItemID.OATHPLATE_HELM, 1), SECOND);
		delay.beforeRender(SECOND);
		assertTrue(sound.isConsumed());
		assertTrue(hidden.get());
		assertEquals(1, timerPauses.get());
		assertEquals(0, popupRestarts.get());
		assertEquals(0, sounds.get());

		delay.beforeRender(7 * SECOND);
		delay.beforeRender(8 * SECOND);
		assertFalse(hidden.get());
		assertEquals(1, popupRestarts.get());
		assertEquals(1, sounds.get());
	}
}
