package com.nextlayer.betweenly.ui

import java.text.Normalizer
import kotlin.random.Random

/**
 * Words for Draw and Guess: simple things that are easy to draw, family friendly, English. Built in, so
 * nothing is downloaded. A word may have a space ("ice cream"). DATA-FLOW: none.
 */
internal object DrawGuessWords {
    private const val RAW = """
        scooter,car,ball,pizza,umbrella,bicycle,bus,train,airplane,helicopter,rocket,boat,ship,
        submarine,truck,tractor,motorcycle,taxi,ambulance,balloon,apple,banana,orange,grape,strawberry,
        cherry,lemon,pear,peach,watermelon,pineapple,mango,coconut,carrot,potato,tomato,onion,corn,
        broccoli,mushroom,pumpkin,cucumber,pepper,garlic,peas,bread,cheese,egg,butter,milk,honey,cake,
        cupcake,cookie,donut,candy,lollipop,chocolate,popcorn,sandwich,burger,taco,noodles,soup,salad,
        pancake,waffle,pie,sushi,rice,fries,pretzel,muffin,jam,juice,tea,coffee,sugar,dog,cat,bird,fish,
        horse,cow,pig,sheep,goat,chicken,duck,rabbit,mouse,lion,tiger,bear,elephant,giraffe,zebra,
        monkey,kangaroo,panda,koala,penguin,owl,eagle,parrot,swan,frog,turtle,snake,crocodile,dinosaur,
        dragon,unicorn,whale,dolphin,shark,octopus,crab,lobster,jellyfish,starfish,seahorse,snail,
        butterfly,bee,ant,spider,ladybug,worm,caterpillar,mosquito,fly,grasshopper,squirrel,hedgehog,
        fox,wolf,deer,camel,gorilla,hippo,rhino,bat,seal,otter,beaver,donkey,peacock,flamingo,pigeon,
        crow,rooster,puppy,kitten,pony,lamb,bunny,chick,tree,flower,rose,tulip,sunflower,leaf,grass,
        bush,cactus,palm,forest,mountain,hill,volcano,river,lake,ocean,wave,island,beach,sand,rock,cave,
        waterfall,desert,jungle,garden,farm,field,bridge,road,path,tunnel,sun,moon,star,cloud,rain,snow,
        snowman,rainbow,lightning,thunder,wind,tornado,fire,ice,smoke,planet,earth,comet,galaxy,
        spaceship,alien,astronaut,telescope,sunrise,sunset,puddle,house,castle,tower,tent,igloo,barn,
        school,hospital,church,bank,shop,market,bakery,library,museum,zoo,circus,stadium,playground,
        lighthouse,windmill,fountain,fence,gate,door,window,roof,chimney,stairs,ladder,elevator,balcony,
        garage,attic,kitchen,bathroom,bedroom,hallway,wall,floor,bed,pillow,blanket,sofa,chair,table,
        desk,lamp,shelf,drawer,mirror,clock,carpet,curtain,candle,vase,frame,picture,radio,television,
        fridge,oven,stove,toaster,kettle,pot,pan,plate,bowl,cup,glass,bottle,fork,spoon,knife,basket,
        bucket,broom,mop,sponge,soap,towel,toothbrush,comb,brush,shampoo,bathtub,shower,sink,tap,
        perfume,lipstick,necklace,ring,bracelet,earring,crown,wallet,hat,cap,scarf,gloves,mittens,socks,
        shoes,boots,sandals,slippers,sneakers,shirt,dress,skirt,pants,shorts,jeans,jacket,coat,sweater,
        pajamas,tie,belt,button,zipper,pocket,backpack,suitcase,purse,handbag,glasses,sunglasses,watch,
        mask,costume,apron,uniform,raincoat,swimsuit,eye,ear,nose,mouth,tooth,tongue,lips,hair,beard,
        mustache,face,head,neck,shoulder,arm,elbow,hand,finger,thumb,nail,leg,knee,foot,toe,heel,heart,
        brain,bone,skeleton,belly,muscle,fist,baby,king,queen,prince,princess,knight,pirate,wizard,
        witch,fairy,mermaid,ghost,robot,clown,magician,ninja,cowboy,doctor,nurse,teacher,farmer,fireman,
        policeman,chef,baker,painter,singer,dancer,sailor,pilot,angel,giant,monster,superhero,scarecrow,
        snowflake,elf,genie,mummy,detective,astronomer,scientist,pencil,pen,crayon,marker,eraser,ruler,
        scissors,glue,tape,paper,book,notebook,envelope,stamp,map,globe,calendar,easel,paintbrush,paint,
        chalk,blackboard,computer,laptop,keyboard,phone,tablet,camera,headphones,speaker,microphone,
        battery,plug,cable,lightbulb,flashlight,magnet,hammer,saw,screwdriver,wrench,screw,drill,shovel,
        rake,hose,wheelbarrow,rope,chain,anchor,key,lock,padlock,toolbox,guitar,piano,drum,violin,
        trumpet,flute,harp,saxophone,accordion,bell,whistle,xylophone,banjo,tambourine,gift,present,
        ribbon,bow,card,confetti,fireworks,piñata,lantern,flag,trophy,medal,ticket,coin,treasure,
        diamond,gem,crystal,football,soccer,basketball,baseball,tennis,golf,bowling,volleyball,hockey,
        rugby,skateboard,skates,skis,sled,kite,frisbee,hoop,racket,helmet,swing,slide,seesaw,trampoline,
        puzzle,dice,cards,chess,domino,doll,teddy,blocks,lego,yoyo,marbles,rattle,jigsaw,bubble,bubbles,
        spinner,top,surfboard,paddle,oar,raft,canoe,hook,pool,float,snorkel,flippers,lifeguard,
        sandcastle,sail,mast,captain,compass,binoculars,campfire,marshmallow,signpost,crosswalk,wheel,
        tire,horn,seatbelt,steering,snowball,icicle,mitten,fireplace,sleigh,reindeer,gingerbread,
        stocking,wreath,bauble,broomstick,cauldron,spiderweb,ice cream,hot dog,sleeping bag,
        traffic light,gas pump,witch hat,road sign,snow globe,toothpaste,
    """

    /** Every word, lower case, no duplicates. About 600. */
    val all: List<String> = RAW.replace("\n", "").split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** Up to [count] different words that are not in [used], at random. If every word is used, the list starts over. */
    fun pick(used: Set<String>, count: Int = 3, random: Random = Random.Default): List<String> {
        val fresh = all.filter { it !in used }
        val pool = if (fresh.size >= count) fresh else all
        return pool.shuffled(random).take(count)
    }

    /** Lower case, accents removed, letters a-z only. "Pinata", "piñata" and "PI NATA" all match. */
    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).filter { it in 'a'..'z' }

    /** True when [guess] is [word], ignoring case, accents and spaces. */
    fun matches(word: String, guess: String): Boolean {
        val g = normalize(guess)
        return g.isNotEmpty() && g == normalize(word)
    }
}
